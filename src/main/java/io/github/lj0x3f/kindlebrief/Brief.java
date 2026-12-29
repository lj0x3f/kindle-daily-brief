package io.github.lj0x3f.kindlebrief;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A stored brief. The key is date + version + id. */
public record Brief(LocalDate date, int version, UUID id, String model, Instant createdAt, BriefContent content) {

    public String fileName() {
        return "Daily-Brief-" + date + (version > 1 ? "-v" + version : "") + ".epub";
    }
}
