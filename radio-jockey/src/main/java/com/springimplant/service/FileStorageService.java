package com.springimplant.service;

import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import com.springimplant.dtos.SongListContent;
import com.springimplant.dtos.SongListUploadResponse;
import com.springimplant.dtos.SongUploadResponse;
import com.springimplant.dtos.StoredFileInfo;

public interface FileStorageService {

    /**
     * Stores an uploaded song in the playlist folder under a timestamp file name.
     *
     * @param file the uploaded audio file
     * @return details of the stored file, including its generated name
     */
    SongUploadResponse storeSong(MultipartFile file);

    /**
     * Validates and stores a CSV song list ({@code Song-Movie} entries) in the playlist folder
     * under a timestamp file name.
     *
     * @param file the uploaded CSV file
     * @return the stored file name with the parsed songs and any entries that could not be parsed
     */
    SongListUploadResponse storeSongList(MultipartFile file);

    /**
     * Lists the song lists and audio files in the playlist folder, newest first.
     *
     * @return the stored files; empty when the folder does not exist yet
     */
    List<StoredFileInfo> listFiles();

    /**
     * Reads and parses a stored CSV song list.
     *
     * @param filename name of a CSV file in the playlist folder
     * @return the parsed songs and any entries that could not be parsed
     */
    SongListContent readSongList(String filename);

    /**
     * Loads a stored file so it can be streamed to the client, e.g. for audio playback.
     *
     * @param filename name of a file in the playlist folder
     * @return the file as a resource
     */
    Resource loadFile(String filename);
}
