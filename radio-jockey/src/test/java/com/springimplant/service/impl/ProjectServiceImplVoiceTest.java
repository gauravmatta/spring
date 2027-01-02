package com.springimplant.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.service.VoiceSampleService;

/** Only the voice check is covered here; the SQL itself is exercised against a real database by hand. */
class ProjectServiceImplVoiceTest {

    @Test
    void unknownVoiceSampleIsBadRequestAndNothingIsWritten() {
        JdbcClient jdbc = mock(JdbcClient.class);
        VoiceSampleService voices = mock(VoiceSampleService.class);
        when(voices.load("nope.mp3")).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "missing"));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> new ProjectServiceImpl(jdbc, voices).updateVoice(1, "nope.mp3"));

        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        verify(jdbc, never()).sql(any());
    }
}
