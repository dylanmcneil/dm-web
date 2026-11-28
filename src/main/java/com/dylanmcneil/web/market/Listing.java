package com.dylanmcneil.web.market;

import java.math.BigDecimal;
import java.util.List;

/**
 * A company on the virtual exchange. All of them are made up.
 *
 * @param volatility typical size of one trade's random price move, as a fraction of the price
 */
public record Listing(String symbol, String name, String sector, BigDecimal openPrice, double volatility) {

	public static final List<Listing> ALL = List.of(
			new Listing("NOVA", "Nova Robotics", "Technology", new BigDecimal("184.20"), 0.0030),
			new Listing("QBIT", "Qubit Labs", "Technology", new BigDecimal("62.75"), 0.0045),
			new Listing("HRBR", "Harbour Freight Lines", "Industrials", new BigDecimal("41.10"), 0.0020),
			new Listing("GRNW", "Greenway Energy", "Energy", new BigDecimal("27.35"), 0.0035),
			new Listing("MDLN", "Meridian Health", "Healthcare", new BigDecimal("118.90"), 0.0018),
			new Listing("FRST", "Firstlight Bank", "Financials", new BigDecimal("73.40"), 0.0015),
			new Listing("ORCH", "Orchard Foods", "Consumer", new BigDecimal("35.60"), 0.0012),
			new Listing("SKYW", "Skyward Aero", "Industrials", new BigDecimal("96.05"), 0.0028));

	public static Listing of(String symbol) {
		return ALL.stream().filter(l -> l.symbol().equals(symbol)).findFirst()
				.orElseThrow(() -> new IllegalArgumentException("Unknown symbol " + symbol));
	}
}
