package dev.livingseasons.core;

public enum Season {
	SPRING, SUMMER, FALL, WINTER;

	public String display() {
		return name().charAt(0) + name().substring(1).toLowerCase(java.util.Locale.ROOT);
	}
}
