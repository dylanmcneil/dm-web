package com.dylanmcneil.web.market;

import java.math.BigDecimal;
import java.time.Instant;

/** One executed trade: the message on the Kafka trades topic, keyed by symbol. */
public record Trade(String id, String symbol, Side side, int quantity, BigDecimal price, String trader,
		Instant time) {

	/** Whether the aggressor was buying or selling. */
	public enum Side { BUY, SELL }
}
