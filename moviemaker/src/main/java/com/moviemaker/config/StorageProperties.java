package com.moviemaker.config;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.file.Path;

/** Root folder on the local drive for sprites, voice clips and rendered movies. */
@Validated
@ConfigurationProperties(prefix = "moviemaker.storage")
public record StorageProperties(@NotNull Path root) {
}
