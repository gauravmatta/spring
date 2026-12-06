package com.example.screeners.dtos;

/** Call (CE) or put (PE) side of an option strike. */
public enum OptionSide {

	CALL, PUT;

	/** This side's leg of the strike; null when that side isn't listed. */
	public OptionLeg of(OptionStrike strike) {
		return this == CALL ? strike.call() : strike.put();
	}

	/** Parses {@code CE}/{@code CALL} or {@code PE}/{@code PUT}, ignoring case. */
	public static OptionSide parse(String value) {
		return switch (value == null ? "" : value.trim().toUpperCase()) {
			case "CE", "CALL" -> CALL;
			case "PE", "PUT" -> PUT;
			default -> throw new IllegalArgumentException("side must be CE or PE, got: " + value);
		};
	}
}
