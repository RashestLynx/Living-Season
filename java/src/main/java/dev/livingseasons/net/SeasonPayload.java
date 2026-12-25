package dev.livingseasons.net;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.core.SeasonClock;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record SeasonPayload(double year, double perTick, float windX, float windZ, boolean blizzard, boolean severe, float fog, long food) implements CustomPacketPayload {
	public static final Type<SeasonPayload> TYPE = new Type<>(LivingSeasons.id("clock"));
	public static final StreamCodec<ByteBuf, SeasonPayload> CODEC = StreamCodec.composite(
		ByteBufCodecs.DOUBLE, SeasonPayload::year,
		ByteBufCodecs.DOUBLE, SeasonPayload::perTick,
		ByteBufCodecs.FLOAT, SeasonPayload::windX,
		ByteBufCodecs.FLOAT, SeasonPayload::windZ,
		ByteBufCodecs.BOOL, SeasonPayload::blizzard,
		ByteBufCodecs.BOOL, SeasonPayload::severe,
		ByteBufCodecs.FLOAT, SeasonPayload::fog,
		ByteBufCodecs.VAR_LONG, SeasonPayload::food,
		SeasonPayload::new);

	public static SeasonPayload of(SeasonClock c) {
		return new SeasonPayload(c.year(), c.yearPerTick(), c.windX(), c.windZ(), c.blizzard(), c.severe(), c.fog(), dev.livingseasons.world.Spoilage.now);
	}

	public SeasonClock clock() {
		return new SeasonClock(year, perTick, windX, windZ, blizzard, severe, fog);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
