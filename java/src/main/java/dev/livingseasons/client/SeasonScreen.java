package dev.livingseasons.client;

import dev.livingseasons.SeasonConfig;
import dev.livingseasons.world.SeasonEngine;
import dev.livingseasons.world.Winter;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/** Settings, reached from the pause menu. Everything applies at once and is saved to config/living_seasons.json. */
public class SeasonScreen extends Screen {
	/** Minecraft days per year the slider stops at. */
	private static final double[] YEARS = {12, 28, 60, 120, 180, 270, 365, 540, 864, 2016, 4032, 8760, 26280};
	private final Screen parent;
	/** Everything has to fit in 240 pixels, the least height the game gives a screen. */
	private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, 20, 28);

	public SeasonScreen(Screen parent) {
		super(Component.translatable("living_seasons.settings"));
		this.parent = parent;
	}

	/** Runs a change on the world's own thread, then saves it. */
	private void change(Consumer<SeasonConfig> edit) {
		var server = minecraft.getSingleplayerServer();
		if (server != null) server.execute(() -> SeasonEngine.configure(edit));
	}

	@Override
	protected void init() {
		SeasonConfig config = SeasonConfig.INSTANCE;
		layout.addTitleHeader(title.copy().append("  -  ").append(Component.translatable("living_seasons.today", SeasonEngine.today())), font);
		GridLayout grid = layout.addToContents(new GridLayout());
		grid.defaultCellSetting().padding(4, 1, 4, 0).alignHorizontallyCenter();
		var rows = grid.createRowHelper(2);
		rows.addChild(new LengthSlider(config.daysPerYear), 2);
		rows.addChild(toggle("away", config.timePassesWhileAway, 150, (c, on) -> c.timePassesWhileAway = on));
		rows.addChild(new DistanceSlider(config.seasonDistance));
		rows.addChild(toggle("food", config.foodSpoils, 150, (c, on) -> c.foodSpoils = on));
		rows.addChild(toggle("leaves", config.leavesFall, 150, (c, on) -> c.leavesFall = on));
		rows.addChild(toggle("roofs", config.roofsCollapse, 150, (c, on) -> c.roofsCollapse = on));
		rows.addChild(toggle("avalanches", config.avalanches, 150, (c, on) -> c.avalanches = on));
		rows.addChild(toggle("blizzards", config.blizzards, 150, (c, on) -> c.blizzards = on));
		rows.addChild(toggle("floods", config.floods, 150, (c, on) -> c.floods = on));
		rows.addChild(toggle("glaciers", config.glaciers, 150, (c, on) -> c.glaciers = on));
		rows.addChild(toggle("dunes", config.dunes, 150, (c, on) -> c.dunes = on));
		rows.addChild(toggle("wildfires", config.wildfires, 150, (c, on) -> c.wildfires = on));
		rows.addChild(toggle("severe", config.severeStorms, 150, (c, on) -> c.severeStorms = on));
		rows.addChild(toggle("tornadoes", config.tornadoes, 150, (c, on) -> c.tornadoes = on));
		rows.addChild(toggle("fog", config.foggyMornings, 150, (c, on) -> c.foggyMornings = on));
		rows.addChild(toggle("footprints", config.footprints, 150, (c, on) -> c.footprints = on));
		rows.addChild(CycleButton.<Integer>builder(v -> Component.translatable("living_seasons.settings.winter." + Winter.LEVELS[v]), Winter.harsh()).withValues(0, 1, 2, 3)
			.withTooltip(v -> Tooltip.create(Component.translatable("living_seasons.settings.winter.tip")))
			.create(0, 0, 150, 20, Component.translatable("living_seasons.settings.winter"), (button, value) -> change(c -> c.winterSurvival = value)));
		layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).width(200).build());
		layout.visitWidgets(this::addRenderableWidget);
		repositionElements();
	}

	private interface Setter {
		void set(SeasonConfig config, boolean on);
	}

	private CycleButton<Boolean> toggle(String key, boolean on, int width, Setter setter) {
		return CycleButton.onOffBuilder(on)
			.withTooltip(v -> Tooltip.create(Component.translatable("living_seasons.settings." + key + ".tip")))
			.create(0, 0, width, 20, Component.translatable("living_seasons.settings." + key), (button, value) -> change(c -> setter.set(c, value)));
	}

	@Override
	protected void repositionElements() {
		layout.arrangeElements();
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}

	/** "30 h 25 min", "3 days". */
	static String real(double minutes) {
		if (minutes < 60) return Math.round(minutes) + " min";
		if (minutes < 48 * 60) {
			long m = Math.round(minutes);
			return m / 60 + " h" + (m % 60 == 0 ? "" : " " + m % 60 + " min");
		}
		double days = minutes / 1440;
		return days < 10 && Math.abs(days - Math.rint(days)) > 0.05 ? "%.1f days".formatted(days) : Math.round(days) + " days";
	}

	private class DistanceSlider extends AbstractSliderButton {
		private static final int LEAST = 4, MOST = 32;
		private int chunks;

		DistanceSlider(int chunks) {
			super(0, 0, 150, 20, Component.empty(), (chunks - LEAST) / (double) (MOST - LEAST));
			this.chunks = chunks;
			setTooltip(Tooltip.create(Component.translatable("living_seasons.settings.distance.tip")));
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.translatable("living_seasons.settings.distance", chunks));
		}

		@Override
		protected void applyValue() {
			int now = LEAST + (int) Math.round(value * (MOST - LEAST));
			value = (now - LEAST) / (double) (MOST - LEAST);
			if (chunks == now) return;
			chunks = now;
			change(c -> c.seasonDistance = now);
		}
	}

	private class LengthSlider extends AbstractSliderButton {
		private double days;

		LengthSlider(double days) {
			super(0, 0, 308, 20, Component.empty(), 0);
			this.days = days;
			int near = 0;
			for (int i = 0; i < YEARS.length; i++) if (Math.abs(YEARS[i] - days) < Math.abs(YEARS[near] - days)) near = i;
			value = near / (YEARS.length - 1.0);
			setTooltip(Tooltip.create(Component.translatable("living_seasons.settings.length.tip")));
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.translatable("living_seasons.settings.length", real(days / 4 * 20), Math.round(days / 4)));
		}

		@Override
		protected void applyValue() {
			int i = (int) Math.round(value * (YEARS.length - 1));
			value = i / (YEARS.length - 1.0);
			if (days == YEARS[i]) return;
			days = YEARS[i];
			change(c -> c.daysPerYear = YEARS[i]);
		}
	}
}
