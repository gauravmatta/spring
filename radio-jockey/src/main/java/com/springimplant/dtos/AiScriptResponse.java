package com.springimplant.dtos;

/** Reply of the ai-service {@code POST /script} endpoint. */
public record AiScriptResponse(String script, String model) {
}
