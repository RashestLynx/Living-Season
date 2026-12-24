package dev.livingseasons.net;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.core.Tornado;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Where the tornado is. A life of 0 means there is none. */
public record TornadoPayload(double x, double z, double driftX, double driftZ, int age, int life) implements CustomPacketPayload {
	public static final Type<TornadoPayload> TYPE = new Type<>(LivingSeasons.id("tornado"));
	public static final StreamCodec<ByteBuf, TornadoPayload> CODEC = StreamCodec.composite(
		ByteBufCodecs.DOUBLE, TornadoPayload::x,
		ByteBufCodecs.DOUBLE, TornadoPayload::z,
		ByteBufCodecs.DOUBLE, TornadoPayload::driftX,
		ByteBufCodecs.DOUBLE, TornadoPayload::driftZ,
		ByteBufCodecs.VAR_INT, TornadoPayload::age,
		ByteBufCodecs.VAR_INT, TornadoPayload::life,
		TornadoPayload::new);

	public static TornadoPayload of(Tornado t) {
		return t == null ? new TornadoPayload(0, 0, 0, 0, 0, 0) : new TornadoPayload(t.startX(), t.startZ(), t.driftX(), t.driftZ(), t.age(), t.life());
	}

	public Tornado tornado() {
		return life == 0 ? null : new Tornado(x, z, driftX, driftZ, age, life);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
