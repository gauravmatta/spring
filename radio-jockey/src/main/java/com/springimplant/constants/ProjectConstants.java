package com.springimplant.constants;

public final class ProjectConstants {

    public static final String API_PROJECTS = "/api/projects";

    public static final String SONGS_PATH = "/{id}/songs";
    public static final String SPEECHES_PATH = "/{id}/speeches";
    public static final String VOICE_PATH = "/{id}/voice";

    public static final int MAX_NAME_LENGTH = 100;
    public static final int MAX_DESCRIPTION_LENGTH = 1000;
    public static final int MAX_SPEECH_LENGTH = 5000;
    public static final int MAX_VOICE_LENGTH = 255;
    public static final int MAX_SONGS_PER_REQUEST = 1000;

    private ProjectConstants() {
    }
}
