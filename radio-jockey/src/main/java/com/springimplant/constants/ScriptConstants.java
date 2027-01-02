package com.springimplant.constants;

public final class ScriptConstants {

    public static final String API_SCRIPTS = "/api/scripts";
    public static final String GENERATE_PATH = "/generate";
    public static final String SAVE_PATH = "/save";
    public static final String GENERATE_SEGMENT_PATH = "/generate-segment";

    public static final String SCRIPT_EXTENSION = "txt";
    /** Longest script the app will save, in characters (a generated script is about 1,000). */
    public static final int MAX_SCRIPT_LENGTH = 5000;
    /** Longest song, movie or folder part used in a file name, in characters. */
    public static final int MAX_NAME_PART_LENGTH = 100;

    private ScriptConstants() {
    }
}
