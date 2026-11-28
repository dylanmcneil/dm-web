-- Trades on the virtual market (/market), saved as they come off Kafka so the market survives restarts.
-- id is the trade's own UUID, so a trade read twice is stored once. Rows older than market.stored-for are pruned.
CREATE TABLE market_trade (
    id        VARCHAR(36)              PRIMARY KEY,
    symbol    VARCHAR(8)               NOT NULL,
    side      VARCHAR(4)               NOT NULL,
    quantity  INTEGER                  NOT NULL,
    price     NUMERIC(12, 2)           NOT NULL,
    trader    VARCHAR(40)              NOT NULL,
    traded_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX market_trade_traded_at ON market_trade (traded_at);
CREATE INDEX market_trade_symbol_traded_at ON market_trade (symbol, traded_at);
