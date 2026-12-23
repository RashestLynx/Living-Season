package dev.livingseasons.client;

import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.core.Weather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/** The wind you hear: louder in the open and higher up, muffled indoors. Follows the Weather volume slider. */
public class WindSound extends AbstractTickableSoundInstance {
	private static WindSound playing;
	private final ClientLevel level;

	private WindSound(ClientLevel level) {
		super(SoundEvents.ELYTRA_FLYING, SoundSource.WEATHER, SoundInstance.createUnseededRandom());
		this.level = level;
		looping = true;
		delay = 0;
		volume = 0.001F;
		relative = true;
		attenuation = Attenuation.NONE;
	}

	static void keepPlaying(Minecraft mc, ClientLevel level) {
		if (level.dimension() != Level.OVERWORLD || playing != null && playing.level == level && mc.getSoundManager().isActive(playing)) return;
		if (level.getGameTime() % 40 != 0) return;
		playing = new WindSound(level);
		mc.getSoundManager().play(playing);
	}

	@Override
	public boolean canStartSilent() {
		return true;
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level != level || mc.player == null) {
			stop();
			return;
		}
		BlockPos at = BlockPos.containing(mc.player.getEyePosition());
		double wind = Weather.wind(SeasonClock.current, level.getGameTime(), level.getRainLevel(1));
		int sky = level.getBrightness(net.minecraft.world.level.LightLayer.SKY, at);
		double open = mc.player.isUnderWater() || sky == 0 ? 0 : level.canSeeSky(at) ? 1 : 0.15 + 0.35 * sky / 15;
		float target = (float) (Math.clamp((wind - 0.25) / 0.75, 0, 1) * open * 0.45 * (1 + Math.clamp((at.getY() - 80) / 100.0, 0, 0.6)));
		volume = Mth.approach(volume, Math.max(0.001F, target), 0.006F);
		pitch = (float) (0.55 + wind * 0.45);
	}
}
