package com.springimplant.dtos;

import java.time.OffsetDateTime;

public record ProjectResponse(long id, String name, String description, String opening, String closing,
        String voice, OffsetDateTime createdAt) {
}
