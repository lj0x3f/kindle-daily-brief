CREATE TABLE daily_brief (
    brief_date DATE        NOT NULL,
    version    INTEGER     NOT NULL CHECK (version > 0),
    id         UUID        NOT NULL,
    model      TEXT        NOT NULL,
    content    JSONB       NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (brief_date, version, id),
    -- The three-part key alone would allow two "version 1" rows for one day.
    UNIQUE (brief_date, version),
    UNIQUE (id)
);

CREATE TABLE delivery (
    brief_date DATE        NOT NULL,
    version    INTEGER     NOT NULL,
    brief_id   UUID        NOT NULL,
    recipient  TEXT        NOT NULL,
    status     TEXT        NOT NULL CHECK (status IN ('SENT', 'FAILED')),
    error      TEXT,
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (brief_date, version, brief_id, recipient),
    FOREIGN KEY (brief_date, version, brief_id) REFERENCES daily_brief
);
