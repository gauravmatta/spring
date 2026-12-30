package com.springimplant.controllers;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.springimplant.constants.SongConstants;
import com.springimplant.dtos.SongResponse;
import com.springimplant.service.SongService;

@RestController
@RequestMapping(SongConstants.API_SONGS)
public class SongController {

    private final SongService songService;

    public SongController(SongService songService) {
        this.songService = songService;
    }

    @GetMapping
    public List<SongResponse> list() {
        return songService.findAll();
    }
}
