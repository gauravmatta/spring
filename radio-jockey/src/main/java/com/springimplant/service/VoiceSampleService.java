package com.springimplant.service;

import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import com.springimplant.dtos.VoiceSampleInfo;

public interface VoiceSampleService {

    /**
     * Stores an uploaded voice sample in the voice samples folder. The file keeps its name (made
     * safe for the file system); if that name is taken, a number is added so nothing is overwritten.
     *
     * @param file the uploaded audio file
     * @return details of the stored sample, including the name it was saved under
     */
    VoiceSampleInfo store(MultipartFile file);

    /**
     * Lists the stored voice samples, newest first.
     *
     * @return the samples; empty when the folder does not exist yet
     */
    List<VoiceSampleInfo> list();

    /**
     * Loads a stored voice sample so it can be streamed for playback.
     *
     * @param filename name of a file in the voice samples folder
     * @return the file as a resource
     */
    Resource load(String filename);
}
