package com.example.screeners.util;

import java.util.List;

import com.example.screeners.dtos.OptionChain;
import com.example.screeners.dtos.OptionStrike;

/**
 * Filters option strikes that match a bearish pattern.
 *
 * Placeholder: the bearish rules have not been defined yet, so {@link #filter} currently
 * returns no strikes. Implement {@link #isBearish(OptionStrike)} to define the pattern.
 */
public final class BearishPatternFilter {

	private BearishPatternFilter() {
	}

	/** Returns the strikes of the chain that match the bearish pattern. */
	public static List<OptionStrike> filter(OptionChain chain) {
		if (chain == null || chain.strikes() == null) {
			return List.of();
		}
		return chain.strikes().stream()
				.filter(BearishPatternFilter::isBearish)
				.toList();
	}

	/** TODO: define the bearish rule for a single strike. */
	static boolean isBearish(OptionStrike strike) {
		return false;
	}
}
