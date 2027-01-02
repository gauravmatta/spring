package com.springimplant.controllers;

import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.springimplant.constants.VoiceSampleConstants;
import com.springimplant.dtos.VoiceSampleInfo;
import com.springimplant.service.VoiceSampleService;

@RestController
@RequestMapping(VoiceSampleConstants.API_VOICE_SAMPLES)
public class VoiceSampleController {

    private final VoiceSampleService voiceSampleService;

    public VoiceSampleController(VoiceSampleService voiceSampleService) {
        this.voiceSampleService = voiceSampleService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<VoiceSampleInfo> upload(@RequestParam(VoiceSampleConstants.FILE_PARAM) MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED).body(voiceSampleService.store(file));
    }

    @GetMapping
    public List<VoiceSampleInfo> list() {
        return voiceSampleService.list();
    }

    /** Streams the raw audio; Spring honours Range requests, so players can seek. */
    @GetMapping(VoiceSampleConstants.FILE_PATH)
    public ResponseEntity<Resource> get(@PathVariable String filename) {
        Resource resource = voiceSampleService.load(filename);
        MediaType type = MediaTypeFactory.getMediaType(resource).orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok().contentType(type).body(resource);
    }
}
