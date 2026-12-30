package com.springimplant.service;

import java.util.List;

import com.springimplant.dtos.SongEntry;
import com.springimplant.dtos.SongResponse;

public interface SongService {

    /**
     * Saves songs to the {@code songs} table. A song whose name and movie (ignoring letter case)
     * are already stored is skipped, so uploading the same list twice adds nothing new.
     *
     * @return how many songs were newly added
     */
    int saveAll(List<SongEntry> songs);

    /** Every stored song, ordered by movie then name. */
    List<SongResponse> findAll();
}
