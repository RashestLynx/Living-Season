package dev.livingseasons.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.Season;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.core.Weather;
import dev.livingseasons.net.SeasonPayload;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

/** Drives everything. Work is done one random column at a time, scaled so a season always gets the same amount of it. */
public class SeasonEngine {
	static final int VISITS_PER_SEASON = 650;
	private static final int MAX_VISITS = 8;
	/** Storms work at the same pace however long the year is: about five layers per stormy Minecraft day. */
	private static final double WEATHER_VISITS_PER_DAY = 93;
	/** A gap in real time this long means nobody was playing: paused, asleep, or an empty server. */
	private static final long AWAY_MS = 60_000;

	private record Save(double year, double speed, double wind, int storm, boolean blizzard, double total, long wall, boolean asked, boolean severe, int tornado, double food, int look, double since, boolean flurry) {
		static final Codec<Save> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.DOUBLE.fieldOf("year").forGetter(Save::year),
			Codec.DOUBLE.fieldOf("speed").forGetter(Save::speed),
			Codec.DOUBLE.fieldOf("wind").forGetter(Save::wind),
			Codec.INT.fieldOf("storm").forGetter(Save::storm),
			Codec.BOOL.fieldOf("blizzard").forGetter(Save::blizzard),
			Codec.DOUBLE.optionalFieldOf("total", 0.0).forGetter(Save::total),
			Codec.LONG.optionalFieldOf("wall", 0L).forGetter(Save::wall),
			Codec.BOOL.optionalFieldOf("asked", false).forGetter(Save::asked),
			Codec.BOOL.optionalFieldOf("severe", false).forGetter(Save::severe),
			Codec.INT.optionalFieldOf("tornado", -1).forGetter(Save::tornado),
			Codec.DOUBLE.optionalFieldOf("food", 0.0).forGetter(Save::food),
			Codec.INT.optionalFieldOf("look", 0).forGetter(Save::look),
			Codec.DOUBLE.optionalFieldOf("since", 0.0).forGetter(Save::since),
			Codec.BOOL.optionalFieldOf("flurry", false).forGetter(Save::flurry)).apply(i, Save::new));
	}

	private static final AttachmentType<Save> SAVE = AttachmentRegistry.createPersistent(LivingSeasons.id("clock"), Save.CODEC);

	private record Later(long at, Runnable run) {
	}

	private static final List<Later> LATER = new ArrayList<>();
	private static ServerLevel overworld;
	private static double year, speed = 1, wind, windTarget;
	/** Ticks until the weather next changes. 0 after a jump in time: roll afresh. */
	private static int stormTimer;
	/** asked: somebody chose this weather, so the drought does not cut it short. raining: what the sky did last tick. */
	private static boolean blizzard, windLocked, asked, raining, severe;
	/** Ticks until this storm brings a tornado, or -1. */
	private static int tornado = -1;
	/** The category somebody asked for, or 0 to leave it to chance. */
	private static int category;
	/** How thick the fog is, 0 to 1. fogLeft: ticks left of a fog somebody asked for. quiet: a morning that stays clear, because somebody chose other weather. */
	private static float fog;
	/** It snows although it does not freeze. */
	private static boolean flurry;
	/** How white the grass is after a frosty night, 0 to 1. */
	private static float rime;
	private static int fogLeft;
	private static long quiet;
	static final String[] COMPASS = {"east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"};
	private static long now;
	/** Seasons elapsed since the world began. Never goes back, so chunks can tell how far behind they are. */
	private static double total;
	/** Raised when an update adds something to the land. Land from an older version gets it at once, and not hours later when it next falls behind. */
	private static final int LOOK = 2;
	/** The total when this world was first opened with that update. */
	private static double since;
	/** Real time of the last tick. */
	private static long wall;
	/** Ticks played, for food to go bad by. Time away does not count, or every pantry would be ruined overnight. */
	private static double food;
	/** 0 = nothing to say, 1 = winter is close, 2 = winter, 3 = its last days, after the new year of the seasons. -1 = just loaded. */
	private static int stage;
	private static String note;
	private static long noteUntil;

	/** Loads this class before any world does: saved data of a type nobody has registered yet is thrown away. */
	public static void init() {
	}

	public static void start(MinecraftServer server) {
		overworld = server.overworld();
		Save s = overworld.getAttached(SAVE);
		if (s == null) s = new Save(SeasonConfig.INSTANCE.startYear, 1, Dunes.heading(overworld), 0, false, 0, 0, false, false, -1, 0, LOOK, 0, false);
		year = SeasonClock.wrap(s.year);
		speed = s.speed;
		wind = windTarget = s.wind;
		stormTimer = s.storm;
		blizzard = s.blizzard;
		total = s.total;
		since = s.since;
		if (s.look != LOOK) repaint();
		asked = s.asked;
		severe = s.severe;
		flurry = s.flurry;
		tornado = s.tornado;
		Twister.clear();
		food = s.food;
		Spoilage.now = (long) food;
		raining = overworld.getLevelData().isRaining();
		now = 0;
		fog = fogLeft = 0;
		quiet = -1;
		stage = -1;
		note = null;
		long gone = System.currentTimeMillis() - s.wall;
		wall = System.currentTimeMillis();
		publish();
		if (s.wall > 0) away(gone);
	}

	public static void stop() {
		overworld = null;
		LATER.clear();
		Twister.clear();
		Avalanche.clear();
		Wildfire.clear();
		Meltwater.clear();
		SnowPhysics.clear();
		CatchUp.clear();
		Glacier.clear();
		Dunes.clear();
	}

	public static void later(int ticks, Runnable run) {
		LATER.add(new Later(now + ticks, run));
	}

	private static double perTick() {
		return speed / (SeasonConfig.INSTANCE.daysPerYear * 24000) * 4;
	}

	private static void publish() {
		double a = Math.toRadians(wind);
		SeasonClock.current = new SeasonClock(year, perTick(), (float) Math.cos(a), (float) Math.sin(a), blizzard, severe, fog, flurry && raining, rime);
		overworld.setAttached(SAVE, new Save(year, speed, wind, stormTimer, blizzard, total, wall, asked, severe, tornado, food, LOOK, since, flurry));
	}

	private static void sync() {
		publish();
		SeasonPayload payload = SeasonPayload.of(SeasonClock.current);
		for (ServerPlayer p : overworld.getServer().getPlayerList().getPlayers()) ServerPlayNetworking.send(p, payload);
	}

	// ---------------------------------------------------------------- controls used by the command

	/** Jumps ahead to the next time it is this time of year. */
	public static void setYear(double y) {
		total += SeasonClock.wrap(y - year);
		year = SeasonClock.wrap(y);
		stormTimer = 0;
		severe = false;
		flurry = false;
		tornado = -1;
		asked = false;
		if (!SeasonClock.current.freezing(64)) blizzard = false;
		sync();
	}

	/** Moves the calendar on by this many Minecraft ticks at once. Chunks catch up as they are seen. */
	public static void skip(double ticks) {
		year = SeasonClock.wrap(year + ticks * perTick());
		total += ticks * perTick();
		stormTimer = 0;
		severe = false;
		flurry = false;
		tornado = -1;
		asked = false;
		blizzard = false;
		// Whole days only, so the sun is where you left it.
		if (overworld.getGameRules().get(GameRules.ADVANCE_TIME)) overworld.setDayTime(overworld.getDayTime() + (long) (ticks / 24000) * 24000);
		sync();
	}

	private static void away(long ms) {
		if (!SeasonConfig.INSTANCE.timePassesWhileAway || ms <= 0 || speed <= 0) return;
		double ticks = ms / 50.0;
		skip(ticks);
		LivingSeasons.LOG.info("Nobody played for {} s: the calendar moved on {} Minecraft days to {}", ms / 1000, "%.1f".formatted(ticks / 24000), today());
		long days = (long) (ticks * speed / 24000);
		if (days < 1) return;
		note = "While you were away " + (days == 1 ? "1 day" : days + " days") + " went by. It is now " + today() + ".";
		noteUntil = now + 200;
		for (ServerPlayer p : overworld.getServer().getPlayerList().getPlayers()) greet(p);
	}

	public static void greet(ServerPlayer p) {
		if (note != null && now <= noteUntil) p.sendSystemMessage(net.minecraft.network.chat.Component.literal(note));
	}

	public static String today() {
		return SeasonClock.current.date() + ", " + SeasonClock.current.stage();
	}

	/** Everything painted up to now is out of date. */
	public static void repaint() {
		// A moment later than anything painted so far.
		since = total += 1e-6;
	}

	static double since() {
		return since;
	}

	static double total() {
		return total;
	}

	/** Changes settings while the game runs. The date stays put; only the pace from here on changes. */
	public static void configure(java.util.function.Consumer<SeasonConfig> edit) {
		edit.accept(SeasonConfig.INSTANCE);
		SeasonConfig.INSTANCE.save();
		if (overworld == null) return;
		if (!SeasonConfig.INSTANCE.blizzards) blizzard = false;
		sync();
	}

	public static void setSpeed(double s) {
		speed = s;
		sync();
	}

	public static void setWind(double degrees) {
		wind = ((degrees % 360) + 360) % 360;
		windLocked = true;
		sync();
	}

	public static void setStorm(ServerLevel level, boolean snow, boolean asBlizzard) {
		blizzard = asBlizzard;
		flurry = false;
		severe = false;
		tornado = -1;
		stormTimer = 12000;
		asked = true;
		fog = fogLeft = 0;
		quiet = Weather.morning(level.getDayTime());
		raining = snow;
		// A little longer than ours, so that the game does not change it first.
		level.setWeatherParameters(snow ? 0 : 12200, snow ? 12200 : 0, snow, false);
		sync();
	}

	/** Snow. When it does not freeze that is a shower, which only early spring and late fall have. False when it is too warm. */
	public static boolean setSnow(ServerLevel level) {
		boolean cold = SeasonClock.current.freezing(66);
		if (!cold && !Weather.showery(SeasonClock.current)) return false;
		setStorm(level, true, false);
		flurry = !cold;
		sync();
		return true;
	}

	/** Light frost needs a dry night. */
	private static float rimeNow(ServerLevel level) {
		if (level.isRaining() || !level.getGameRules().get(GameRules.ADVANCE_WEATHER)) return 0;
		long time = level.getDayTime();
		float white = Weather.rimeAt(time);
		return white > 0 && Weather.frostyNight(SeasonClock.current, Weather.morning(time), level.getSeed()) ? white : 0;
	}

	/** Fog for the next ten minutes, whatever the time of day. */
	public static void setFog(ServerLevel level) {
		setStorm(level, false, false);
		fogLeft = 12000;
		fog = 1;
		sync();
	}

	/** Fog lies under a dry sky only. */
	private static float fogNow(ServerLevel level) {
		if (fogLeft > 0) fogLeft--;
		if (level.isRaining()) return 0;
		if (fogLeft > 0) return Math.min(1, fogLeft / 1200F);
		long time = level.getDayTime(), morning = Weather.morning(time);
		if (!SeasonConfig.INSTANCE.foggyMornings || morning == quiet || !level.getGameRules().get(GameRules.ADVANCE_WEATHER)) return 0;
		float thick = Weather.fogAt(time);
		return thick > 0 && Weather.foggy(SeasonClock.current, morning, level.getSeed()) ? thick : 0;
	}

	/** A severe thunderstorm. False in winter, when it is too cold for one. */
	public static boolean setSevere(ServerLevel level, boolean withTornado, int asCategory) {
		if (SeasonClock.current.freezing(66)) return false;
		setStorm(level, true, false);
		level.setWeatherParameters(0, 12200, true, true);
		severe = true;
		tornado = withTornado ? 100 : brew(level);
		category = asCategory;
		sync();
		return true;
	}

	/** Rolls whether this storm brings a tornado, and when. */
	private static int brew(ServerLevel level) {
		if (!SeasonConfig.INSTANCE.tornadoes || !dev.livingseasons.core.Tornado.strikes(level.random)) return -1;
		return stormTimer / 6 + level.random.nextInt(stormTimer / 3 + 1);
	}

	private static void severeStorm(ServerLevel level) {
		if (severe && (!level.getLevelData().isRaining() || SeasonClock.current.freezing(66))) {
			severe = false;
			tornado = -1;
			sync();
		}
		if (severe) {
			Twister.flashes(level);
			// With nobody about, or everybody too spread out, it waits.
			if (tornado > 0) tornado--;
			else if (tornado == 0 && now % 20 == 0 && Twister.form(level, category > 0 ? category : dev.livingseasons.core.Tornado.roll(level.random))) tornado = -1;
		}
		Twister.tick(level, severe);
	}

	// ---------------------------------------------------------------- ticking

	public static void tick(ServerLevel level) {
		if (overworld != level) return;
		now++;
		long real = System.currentTimeMillis();
		long gap = real - wall;
		wall = real;
		if (gap > AWAY_MS) away(gap);
		if (!LATER.isEmpty()) {
			List<Later> due = LATER.stream().filter(l -> l.at <= now).toList();
			LATER.removeAll(due);
			due.forEach(l -> l.run.run());
		}
		year = SeasonClock.wrap(year + perTick());
		total += perTick();
		if (!windLocked) {
			double turn = Math.clamp(windTarget - wind, -0.02, 0.02);
			wind += turn;
			if (wind < 0 || wind >= 360) {
				double whole = wind < 0 ? 360 : -360;
				wind += whole;
				windTarget += whole;
			}
		}
		food += speed;
		Spoilage.now = (long) food;
		weather(level);
		severeStorm(level);
		fog = fogNow(level);
		rime = rimeNow(level);
		publish();
		winterIsComing(level.getServer());
		if (now % 20 == 0) sync();
		Avalanche.tickAll();
		Meltwater.tick(level);
		CatchUp.tick(level);
		if (speed > 0) Dunes.tick(level);
		for (ServerPlayer p : level.players()) dev.livingseasons.item.Warmth.tick(level, p);
		for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) Spoilage.tick(p);
		droughtLightning(level);
	}

	/** Time to fill the pantry, and then the word that it is too late. */
	private static void winterIsComing(MinecraftServer server) {
		int was = stage;
		stage = SeasonClock.current.dormant(66) && year > 2 ? 2 : SeasonClock.current.freezing(66) || SeasonClock.current.dormant(66) ? 3 : year >= 2.6 && year < 2.88 ? 1 : 0;
		boolean harsh = Winter.harsh() > 0, over = was >= 2 && stage == 0 && year < 1;
		if (was < 0 || stage == was || stage == 3 || stage == 0 && !(over && harsh)) return;
		var say = over ? net.minecraft.network.chat.Component.translatable("living_seasons.winter.over")
			: stage == 2 ? net.minecraft.network.chat.Component.translatable("living_seasons.winter.here" + (harsh ? ".harsh" : ""))
			: net.minecraft.network.chat.Component.translatable("living_seasons.winter.soon" + (harsh ? ".harsh" : ""), Math.max(1, Math.round((2.88 - year) / 4 * SeasonConfig.INSTANCE.daysPerYear)));
		for (ServerPlayer p : server.getPlayerList().getPlayers()) p.sendSystemMessage(say);
	}

	/** Weather to suit the season, one random spell after another. See {@link Weather}. */
	private static void weather(ServerLevel level) {
		SeasonClock clock = SeasonClock.current;
		if (blizzard && !clock.freezing(66)) {
			blizzard = false;
			sync();
		}
		if (!level.getGameRules().get(GameRules.ADVANCE_WEATHER)) return;
		boolean wet = level.getLevelData().isRaining();
		if (wet != raining) {
			// Somebody used /weather or slept through a storm: go along with it.
			raining = wet;
			stormTimer = 12000;
			asked = true;
			severe = false;
			flurry = false;
			tornado = -1;
			if (!wet && blizzard) {
				blizzard = false;
				sync();
			}
		}
		boolean fresh = stormTimer <= 0, driedUp = !asked && level.isRaining() && Weather.parched(clock) && stormTimer > 200;
		if (driedUp) stormTimer = 200;
		if (--stormTimer > 0) return;
		Weather.Spell spell = Weather.next(clock, level.isRaining(), fresh, SeasonConfig.INSTANCE.blizzards, speed > 1 ? -1 : level.getDayTime(), level.random);
		stormTimer = (int) Math.max(200, spell.length() / Math.max(1, speed));
		blizzard = spell.blizzard();
		flurry = spell.flurry();
		severe = spell.thunder() && SeasonConfig.INSTANCE.severeStorms && Weather.severe(level.random);
		tornado = severe ? brew(level) : -1;
		category = 0;
		asked = false;
		raining = spell.wet();
		level.setWeatherParameters(spell.wet() ? 0 : stormTimer + 200, spell.wet() ? stormTimer + 200 : 0, spell.wet(), spell.thunder());
		// The wind comes round with the weather.
		if (!windLocked) windTarget = wind + (level.random.nextDouble() - 0.5) * 120;
		sync();
	}

	/** How much of a blizzard gets through to somebody, 0 to 1. */
	public static float exposure(ServerPlayer p) {
		return inBlizzard(p) ? 1 - dev.livingseasons.item.WarmArmor.protection(p) : 0;
	}

	/** Out in the open, in the snow, while a blizzard blows. A roof is shelter. */
	public static boolean inBlizzard(ServerPlayer p) {
		if (!SeasonClock.current.blizzard() || p.level() != overworld || p.isCreative() || p.isSpectator() || !overworld.isRaining()) return false;
		BlockPos eye = BlockPos.containing(p.getEyePosition());
		// Anything solid overhead is a roof, glass included.
		return overworld.getHeight(Heightmap.Types.MOTION_BLOCKING, eye.getX(), eye.getZ()) <= eye.getY() && overworld.getBiome(eye).value().getPrecipitationAt(eye, overworld.getSeaLevel()) == Biome.Precipitation.SNOW;
	}

	private static void droughtLightning(ServerLevel level) {
		SeasonConfig config = SeasonConfig.INSTANCE;
		if (!config.wildfires || config.droughtLightningPerSummer <= 0 || level.isRaining() || SeasonClock.current.drought() <= 0.25) return;
		// Most of them in August. All in all the drought is worth half a season of the worst of it.
		double chance = config.droughtLightningPerSummer * perTick() * SeasonClock.current.drought() / 0.5;
		for (ServerPlayer p : level.players()) {
			if (level.random.nextDouble() >= chance) continue;
			double a = level.random.nextDouble() * Math.PI * 2, r = 35 + level.random.nextDouble() * 45;
			strike(level, p.getBlockX() + (int) (Math.cos(a) * r), p.getBlockZ() + (int) (Math.sin(a) * r));
		}
	}

	public static void strike(ServerLevel level, int x, int z) {
		strike(level, x, z, false);
	}

	/** Lightning that carries this tag is only for show. */
	public static final String HARMLESS = "living_seasons.harmless";

	static void strike(ServerLevel level, int x, int z, boolean harmless) {
		if (SnowPhysics.chunk(level, x, z) == null) return;
		BlockPos at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z));
		LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.EVENT);
		if (bolt == null) return;
		bolt.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
		if (harmless) {
			bolt.setVisualOnly(true);
			bolt.addTag(HARMLESS);
		}
		level.addFreshEntity(bolt);
	}

	/** False while somebody has paused the seasons. */
	static boolean running() {
		return speed > 0;
	}

	/** Called for every ticking overworld chunk, every tick. */
	public static void tickChunk(ServerLevel level, LevelChunk chunk) {
		if (level != overworld || speed <= 0) return;
		if (!CatchUp.inReach(level, chunk) || CatchUp.behind(chunk)) return;
		Dunes.awake(level, chunk);
		long turn = level.getGameTime() + chunk.getPos().x * 7L + chunk.getPos().z * 5L;
		if (turn % TIDY_EVERY == 0) {
			int n = (int) (turn / TIDY_EVERY & 255);
			tidy(level, SeasonClock.current, chunk, chunk.getPos().getMinBlockX() + (n & 15), chunk.getPos().getMinBlockZ() + (n >> 4));
		}
		double season = 256 * VISITS_PER_SEASON * perTick();
		work(level, chunk, season, true);
		// Winter weather keeps its own pace.
		if (SeasonClock.current.freezing(320) || SeasonClock.current.flurry()) work(level, chunk, Math.max(season, 256 * WEATHER_VISITS_PER_DAY / 24000 * speed), false);
	}

	/** Ticks between looks at one column after another for leftover snow. The whole chunk takes five minutes. */
	private static final int TIDY_EVERY = 23;

	/** Looks for snow left behind between the trees and the ground, and in summer for any at all. However slowly the seasons go, every column has its turn within a few minutes. */
	public static void tidy(ServerLevel level, SeasonClock clock, LevelChunk chunk, int x, int z) {
		int g = SnowPhysics.ground(level, x, z);
		if (g == SnowPhysics.NONE || g <= level.getMinY()) return;
		BlockPos at = new BlockPos(x, g, z);
		Biome biome = level.getBiome(at).value();
		if (!Seasonal.is(biome)) return;
		boolean warm = !clock.freezing(g) && !biome.coldEnoughToSnow(at, level.getSeaLevel());
		SnowPhysics.leftover(level, chunk, x, z, warm && clock.localYear(g) >= 0.5 ? 8 : 0);
		if (!warm || clock.localYear(g) < 1) return;
		// By summer whatever the sun missed is gone as well.
		SnowPhysics.setDepth(level, x, g, z, 0);
		SnowPhysics.setDepth(level, x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1, z, 0);
	}

	private static void work(ServerLevel level, LevelChunk chunk, double wanted, boolean season) {
		int visits = (int) Math.min(MAX_VISITS, wanted);
		if (level.random.nextDouble() < Math.min(MAX_VISITS, wanted) - visits) visits++;
		double boost = Math.max(1, wanted / MAX_VISITS);
		for (int i = 0; i < visits; i++)
			visit(level, SeasonClock.current, chunk, chunk.getPos().getMinBlockX() + level.random.nextInt(16), chunk.getPos().getMinBlockZ() + level.random.nextInt(16),
				season ? boost : 0, season ? 0 : boost, level.isRaining());
	}

	/** One column's share of the season. Boost makes up for visits skipped when time is running very fast. */
	public static void visit(ServerLevel level, LevelChunk chunk, int x, int z, double boost) {
		visit(level, SeasonClock.current, chunk, x, z, boost, boost, level.isRaining());
	}

	/** Snow that slid or blew over the border into land without seasons lies on warm ground, and melts whatever the time of year. */
	private static void stray(ServerLevel level, LevelChunk chunk, int x, int g, int z, double boost) {
		int floor = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
		for (int y = g; ; y = floor) {
			int d = SnowPhysics.depth(level, x, y, z);
			// Snow far from any border was put there by somebody.
			if (d > 0 && nearSeasons(level, x, y, z)) {
				double rate = 0.45 * boost;
				int layers = (int) rate + (level.random.nextDouble() < rate - (int) rate ? 1 : 0);
				if (layers > 0) SnowPhysics.setDepth(level, x, y, z, Math.max(0, d - layers));
			}
			if (floor >= y) return;
		}
	}

	private static boolean nearSeasons(ServerLevel level, int x, int y, int z) {
		for (int r = 8; r <= 24; r += 8) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
			if (dx == 0 && dz == 0) continue;
			BlockPos p = new BlockPos(x + dx * r, y, z + dz * r);
			if (level.hasChunkAt(p) && Seasonal.is(level.getBiome(p).value())) return true;
		}
		return false;
	}

	/** A snow shower whitens ground that is not frozen, but never a field. One layer, for a second could slide onto one. It is gone again within hours. */
	private static void shower(ServerLevel level, SeasonClock clock, int x, int g, int z, int d, double weather, boolean storm) {
		var random = level.random;
		if (storm && clock.flurry()) {
			if (d < 1 && random.nextDouble() < 0.05 * weather && !level.getBlockState(new BlockPos(x, g - 1, z)).is(net.minecraft.world.level.block.Blocks.FARMLAND)) SnowPhysics.snowfall(level, x, g, z, 1);
		} else if (!storm && d > 0 && d <= 2 && level.isBrightOutside() && random.nextDouble() < 0.08 * weather) SnowPhysics.setDepth(level, x, g, z, d - 1);
	}

	/** boost scales the slow work of the season, weather the snowfall and drifting. Zero skips either. */
	public static void visit(ServerLevel level, SeasonClock clock, LevelChunk chunk, int x, int z, double boost, double weather, boolean storm) {
		int g = SnowPhysics.ground(level, x, z);
		if (g == SnowPhysics.NONE || g <= level.getMinY()) return;
		BlockPos at = new BlockPos(x, g, z);
		Biome biome = level.getBiome(at).value();
		if (!Seasonal.is(biome)) {
			if (boost > 0) stray(level, chunk, x, g, z, boost);
			return;
		}
		var random = level.random;
		boolean alwaysCold = biome.coldEnoughToSnow(at, level.getSeaLevel());
		int d = SnowPhysics.depth(level, x, g, z);

		if (clock.freezing(g) || alwaysCold) {
			if (storm && weather > 0) {
				// Higher ground catches more. Blizzards dump twice as much.
				double fall = 0.055 * clock.snows() * (1 + Math.clamp((g - 66) / 50.0, 0, 1.2)) * (clock.blizzard() ? 2 : 1) * weather;
				int layers = (int) fall + (random.nextDouble() < fall - (int) fall ? 1 : 0);
				if (layers > 0 && d < SnowPhysics.snowfallCap(level, x, g, z)) SnowPhysics.snowfall(level, x, g, z, layers);
			}
			if (d > 0 && weather > 0) {
				if (SnowPhysics.warm(level, x, g, z)) {
					if (random.nextDouble() < 0.5 * weather) SnowPhysics.setDepth(level, x, g, z, Math.max(0, d - 2));
				} else if (!CatchUp.rough()) {
					// As many gusts as the time since the last look makes, or the snow would win whenever time runs fast.
					double wind = (clock.blizzard() ? 0.35 : storm ? 0.15 : 0.05) * weather;
					int gusts = Math.min(20, (int) wind + (random.nextDouble() < wind - (int) wind ? 1 : 0));
					while (gusts-- > 0 && SnowPhysics.drift(level, clock, x, g, z, SnowPhysics.depth(level, x, g, z)));
				}
			}
			if (boost <= 0) return;
			if (clock.freezing(g)) IceWork.freeze(level, chunk, x, g, z, boost);
			if (level.getBlockState(at).is(ModBlocks.FLOODWATER) && random.nextDouble() < 0.1 * boost) Meltwater.dry(level, at);
		} else {
			if (weather > 0 && !CatchUp.running()) shower(level, clock, x, g, z, d, weather, storm);
			if (boost <= 0) return;
			if (d > 0) Meltwater.melt(level, clock, x, g, z, d, boost);
			else SnowPhysics.restorePlants(level, chunk, x, z);
			// Snow that fell before the leaves came back lies in full shade under the canopy.
			int floor = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
			if (floor < g) {
				int under = SnowPhysics.depth(level, x, floor, z);
				if (under > 0) Meltwater.melt(level, clock, x, floor, z, under, boost);
				else SnowPhysics.restorePlants(level, chunk, x, z);
			}
			if (clock.thaw(g) > 0.1) IceWork.thaw(level, chunk, x, g, z, 0.05 * boost);
			if (clock.evaporating()) Meltwater.evaporate(level, clock, x, z, boost);
		}

		// Everything else here goes by the ground as it was.
		double creep = 0.15 * boost;
		if (Glacier.visit(level, clock, chunk, x, z, (int) creep + (random.nextDouble() < creep - (int) creep ? 1 : 0), alwaysCold)) return;
		// It takes a look at the whole column, so only now and then.
		double often = Math.min(1, 0.05 * boost);
		if (random.nextDouble() < often) {
			double melts = clock.freezing(g) || alwaysCold ? 0 : 0.3 * clock.thaw(g) * boost / often;
			SnowPhysics.leftover(level, chunk, x, z, (int) melts + (random.nextDouble() < melts - (int) melts ? 1 : 0));
		}
		if (SeasonConfig.INSTANCE.leavesFall && clock.leafDrop(g) > 0) FallLeaves.drop(level, clock, chunk, x, z, boost);
		if (clock.leavesRegrow(g)) FallLeaves.regrow(level, clock, chunk, x, z, boost);
		if (d == 0) {
			int bare = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
			if (level.getBlockState(new BlockPos(x, bare, z)).is(ModBlocks.LEAF_PILE)) {
				double y = clock.localYear(g);
				if (y > 2 && y < 3 && random.nextDouble() < 0.1 * boost) FallLeaves.sweep(level, clock, x, bare, z);
				else if (y < 2 && random.nextDouble() < 0.05 * boost) FallLeaves.rot(level, x, bare, z);
			}
			Regrowth.grow(level, clock, x, g, z, boost);
		}
	}

	public static String status(ServerLevel level, BlockPos at) {
		SeasonClock c = SeasonClock.current;
		int g = SnowPhysics.ground(level, at.getX(), at.getZ());
		String tornado = Twister.where(at);
		var t = dev.livingseasons.core.Tornado.current;
		return "%s. %s, %.0f%% through the season (year %.2f), speed x%s. At your height it feels like %.2f. Wind blowing %s%s. Snow here: %d layers.%s%s".formatted(c.date(),
			c.stage(), (year - (int) year) * 100, year, speed == (long) speed ? String.valueOf((long) speed) : String.valueOf(speed), c.localYear(at.getY()),
			COMPASS[(int) Math.round(wind / 45) % 8], c.blizzard() ? ", BLIZZARD" : !level.isRaining() ? fog > 0.3F ? ", foggy" : "" : c.flurry() || c.freezing(66) ? ", snowing" : severe ? ", SEVERE THUNDERSTORM" : level.isThundering() ? ", thunderstorm" : ", raining",
			g == SnowPhysics.NONE ? 0 : SnowPhysics.depth(level, at.getX(), g, at.getZ()),
			tornado == null ? "" : " CATEGORY " + t.category() + (t.water() ? " WATERSPOUT " : " TORNADO ") + tornado + ".",
			CatchUp.waiting() == 0 ? "" : " " + CatchUp.waiting() + " chunks are still catching up.");
	}
}
