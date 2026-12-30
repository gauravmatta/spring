package com.springimplant.service.impl;

import java.util.Arrays;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.springimplant.dtos.SongEntry;
import com.springimplant.dtos.SongResponse;
import com.springimplant.service.SongService;

@Service
public class SongServiceImpl implements SongService {

    private static final String INSERT = "INSERT INTO songs (name, movie) VALUES (?, ?) ON CONFLICT DO NOTHING";

    private final JdbcTemplate jdbc;

    public SongServiceImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public int saveAll(List<SongEntry> songs) {
        if (songs.isEmpty()) {
            return 0;
        }
        int[][] counts = jdbc.batchUpdate(INSERT, songs, songs.size(),
                (ps, song) -> {
                    ps.setString(1, song.song());
                    ps.setString(2, song.movie());
                });
        return Arrays.stream(counts).flatMapToInt(Arrays::stream).sum();
    }

    @Override
    public List<SongResponse> findAll() {
        return jdbc.query("SELECT id, name, movie FROM songs ORDER BY lower(movie), lower(name), id",
                (rs, row) -> new SongResponse(rs.getLong("id"), rs.getString("name"), rs.getString("movie")));
    }
}
