package com.zoo.commandblockinspector.client.config;

import java.util.Locale;

/** Interpolation curves used by the panel animations. */
public enum Easing {
	LINEAR,
	SMOOTH,
	SINE,
	CUBIC,
	EXPONENTIAL;

	/** Maps a linear 0..1 progress onto the curve. */
	public float apply(float progress) {
		float t = Math.clamp(progress, 0.0F, 1.0F);

		return switch (this) {
			case LINEAR -> t;
			case SMOOTH -> t * t * (3.0F - 2.0F * t);
			case SINE -> (float) Math.sin(t * Math.PI / 2.0);
			case CUBIC -> 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t);
			case EXPONENTIAL -> t >= 1.0F ? 1.0F : 1.0F - (float) Math.pow(2.0, -10.0 * t);
		};
	}

	public Easing next() {
		Easing[] values = values();
		return values[(ordinal() + 1) % values.length];
	}

	public String translationKey() {
		return "command_block_inspector.config.style." + name().toLowerCase(Locale.ROOT);
	}
}
