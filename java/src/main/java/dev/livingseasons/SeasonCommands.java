package dev.livingseasons;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.livingseasons.core.Season;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public class SeasonCommands {
	private static int say(CommandContext<CommandSourceStack> c, String text) {
		c.getSource().sendSuccess(() -> Component.literal(text), true);
		return 1;
	}

	/** Category 0 leaves it to chance. */
	private static int tornado(CommandContext<CommandSourceStack> c, int category) {
		return say(c, SeasonEngine.setSevere(level(c), true, category) ? "A severe thunderstorm rolls in, and a tornado will form far away in a few seconds" : "It is too cold for a tornado in winter");
	}

	private static ServerLevel level(CommandContext<CommandSourceStack> c) {
		return c.getSource().getServer().overworld();
	}

	private static BlockPos at(CommandContext<CommandSourceStack> c) {
		return BlockPos.containing(c.getSource().getPosition());
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		var set = literal("set");
		for (Season s : Season.values()) {
			set.then(literal(s.name().toLowerCase(java.util.Locale.ROOT))
				.executes(c -> {
					SeasonEngine.setYear(s.ordinal());
					return say(c, "It is now the start of " + s.display());
				})
				.then(argument("percent", DoubleArgumentType.doubleArg(0, 100)).executes(c -> {
					double p = DoubleArgumentType.getDouble(c, "percent");
					SeasonEngine.setYear(s.ordinal() + Math.min(p, 99.9) / 100);
					return say(c, "It is now " + s.display() + ", " + Math.round(p) + "% through");
				})));
		}
		for (int i = 0; i < SeasonClock.STAGES.length; i++) {
			int stage = i;
			set.then(literal(SeasonClock.STAGES[i].toLowerCase(java.util.Locale.ROOT).replaceAll("\\W", "_"))
				.executes(c -> {
					SeasonEngine.setYear(SeasonClock.stageStart(stage, 0));
					return say(c, "It is now " + SeasonEngine.today());
				})
				.then(argument("percent", DoubleArgumentType.doubleArg(0, 100)).executes(c -> {
					SeasonEngine.setYear(SeasonClock.stageStart(stage, Math.min(DoubleArgumentType.getDouble(c, "percent"), 99.9) / 100));
					return say(c, "It is now " + SeasonEngine.today());
				})));
		}
		var wind = literal("wind").then(argument("degrees", DoubleArgumentType.doubleArg(-360, 360)).executes(c -> {
			SeasonEngine.setWind(DoubleArgumentType.getDouble(c, "degrees"));
			return say(c, "Wind changed");
		}));
		String[] names = {"east", "south", "west", "north"};
		for (int i = 0; i < 4; i++) {
			int deg = i * 90;
			String name = names[i];
			wind.then(literal(name).executes(c -> {
				SeasonEngine.setWind(deg);
				return say(c, "The wind now blows toward the " + name);
			}));
		}
		var winter = literal("winter");
		for (int i = 0; i < Winter.LEVELS.length; i++) {
			int how = i;
			winter.then(literal(Winter.LEVELS[i]).executes(c -> {
				SeasonEngine.configure(config -> config.winterSurvival = how);
				return say(c, "Harsh winter: " + Winter.LEVELS[how]);
			}));
		}
		var weather = literal("weather")
			.then(literal("clear").executes(c -> {
				SeasonEngine.setStorm(level(c), false, false);
				return say(c, "Skies clear");
			}))
			.then(literal("storm").executes(c -> {
				SeasonEngine.setStorm(level(c), true, false);
				return say(c, "A storm rolls in");
			}))
			.then(literal("snow").executes(c -> say(c, SeasonEngine.setSnow(level(c)) ? "Snow starts to fall" : "It is too warm for snow")))
			.then(literal("fog").executes(c -> {
				SeasonEngine.setFog(level(c));
				return say(c, "Fog gathers in the low land");
			}))
			.then(literal("severe").executes(c -> say(c, SeasonEngine.setSevere(level(c), false, 0) ? "A severe thunderstorm rolls in. Four in ten bring a tornado" : "It is too cold for a thunderstorm in winter")))
			.then(literal("tornado").executes(c -> tornado(c, 0))
				.then(argument("category", IntegerArgumentType.integer(1, 5)).executes(c -> tornado(c, IntegerArgumentType.getInteger(c, "category")))))
			.then(literal("blizzard").executes(c -> {
				SeasonEngine.setStorm(level(c), true, true);
				return say(c, "A blizzard hits (it only bites where it is cold enough to snow)");
			}));

		dispatcher.register(literal("seasons")
			.executes(c -> say(c, SeasonEngine.status(level(c), at(c))))
			.then(literal("status").executes(c -> say(c, SeasonEngine.status(level(c), at(c)))))
			.then(set.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
			.then(literal("speed").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(argument("multiplier", DoubleArgumentType.doubleArg(0, 10000)).executes(c -> {
					double s = DoubleArgumentType.getDouble(c, "multiplier");
					SeasonEngine.setSpeed(s);
					return say(c, s == 0 ? "Seasons paused" : "Seasons now run at x" + s);
				})))
			.then(literal("yearlength").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(argument("days", DoubleArgumentType.doubleArg(1, 1000000)).executes(c -> {
					double days = DoubleArgumentType.getDouble(c, "days");
					SeasonEngine.configure(config -> config.daysPerYear = days);
					return say(c, "A year now lasts %.0f Minecraft days, so a season is %.1f real hours".formatted(days, days / 12));
				})))
			.then(winter.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
			.then(literal("skip").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(argument("days", DoubleArgumentType.doubleArg(0, 100000)).executes(c -> {
					SeasonEngine.skip(DoubleArgumentType.getDouble(c, "days") * 24000);
					return say(c, "It is now " + SeasonEngine.today());
				})))
			.then(wind.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
			.then(weather.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
			.then(literal("avalanche").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
				BlockPos p = at(c);
				return Avalanche.trigger(level(c), p.getX(), p.getZ()) ? say(c, "The slope lets go!")
					: say(c, "Nothing moves. It needs a treeless slope with at least " + Avalanche.LOADED + " layers of snow.");
			}))
			.then(literal("lightning").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
				BlockPos p = BlockPos.containing(c.getSource().getPosition().add(c.getSource().getEntity() == null ? net.minecraft.world.phys.Vec3.ZERO : c.getSource().getEntity().getLookAngle().multiply(20, 0, 20)));
				SeasonEngine.strike(level(c), p.getX(), p.getZ());
				return say(c, "Lightning strikes");
			})));
	}
}
