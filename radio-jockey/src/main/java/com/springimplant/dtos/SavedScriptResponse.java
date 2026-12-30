package com.springimplant.dtos;

/** @param path where the script was written, relative to the script folder, e.g. {@code 1-Morning Show/7-Tujhko.txt} */
public record SavedScriptResponse(String path) {
}
