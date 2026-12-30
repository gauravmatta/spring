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

import com.springimplant.constants.FileConstants;
import com.springimplant.dtos.SongListContent;
import com.springimplant.dtos.SongListUploadResponse;
import com.springimplant.dtos.SongUploadResponse;
import com.springimplant.dtos.StoredFileInfo;
import com.springimplant.service.FileStorageService;
import com.springimplant.service.SongService;

@RestController
@RequestMapping(FileConstants.API_FILES)
public class FileController {

    private final FileStorageService fileStorageService;
    private final SongService songService;

    public FileController(FileStorageService fileStorageService, SongService songService) {
        this.fileStorageService = fileStorageService;
        this.songService = songService;
    }

    @PostMapping(value = FileConstants.UPLOAD_PATH, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<SongUploadResponse> uploadSong(@RequestParam(FileConstants.FILE_PARAM) MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED).body(fileStorageService.storeSong(file));
    }

    @PostMapping(value = FileConstants.UPLOAD_SONG_LIST_PATH, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<SongListUploadResponse> uploadSongList(
            @RequestParam(FileConstants.FILE_PARAM) MultipartFile file) {
        SongListUploadResponse response = fileStorageService.storeSongList(file);
        songService.saveAll(response.songs());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public List<StoredFileInfo> listFiles() {
        return fileStorageService.listFiles();
    }

    @GetMapping(FileConstants.SONGS_PATH)
    public SongListContent readSongList(@PathVariable String filename) {
        return fileStorageService.readSongList(filename);
    }

    /** Streams the raw file; Spring honours Range requests, so audio players can seek. */
    @GetMapping(FileConstants.FILE_PATH)
    public ResponseEntity<Resource> getFile(@PathVariable String filename) {
        Resource resource = fileStorageService.loadFile(filename);
        MediaType type = MediaTypeFactory.getMediaType(resource).orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok().contentType(type).body(resource);
    }
}
