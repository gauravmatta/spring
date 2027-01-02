package com.springimplant.service.impl;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.springimplant.dtos.ProjectResponse;
import com.springimplant.dtos.ProjectSongRef;
import com.springimplant.dtos.ProjectSongResponse;
import com.springimplant.service.ProjectService;
import com.springimplant.service.VoiceSampleService;

@Service
public class ProjectServiceImpl implements ProjectService {

    private static final String COLUMNS = "id, name, description, opening, closing, voice, created_at";

    private final JdbcClient jdbc;
    private final VoiceSampleService voiceSampleService;

    public ProjectServiceImpl(JdbcClient jdbc, VoiceSampleService voiceSampleService) {
        this.jdbc = jdbc;
        this.voiceSampleService = voiceSampleService;
    }

    @Override
    public ProjectResponse create(String name, String description) {
        String cleanName = name.trim();
        try {
            return jdbc.sql("INSERT INTO projects (name, description) VALUES (:name, :description) RETURNING " + COLUMNS)
                    .param("name", cleanName)
                    .param("description", blankToNull(description))
                    .query(ProjectServiceImpl::map)
                    .single();
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A project named \"" + cleanName + "\" already exists");
        }
    }

    @Override
    public ProjectResponse updateSpeeches(long projectId, String opening, String closing) {
        return jdbc.sql("UPDATE projects SET opening = :opening, closing = :closing WHERE id = :id RETURNING " + COLUMNS)
                .param("id", projectId)
                .param("opening", blankToNull(opening))
                .param("closing", blankToNull(closing))
                .query(ProjectServiceImpl::map)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found: " + projectId));
    }

    @Override
    public ProjectResponse updateVoice(long projectId, String voice) {
        String cleanVoice = blankToNull(voice);
        if (cleanVoice != null) {
            try {
                voiceSampleService.load(cleanVoice);
            } catch (ResponseStatusException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Voice sample not found: " + cleanVoice);
            }
        }
        return jdbc.sql("UPDATE projects SET voice = :voice WHERE id = :id RETURNING " + COLUMNS)
                .param("id", projectId)
                .param("voice", cleanVoice)
                .query(ProjectServiceImpl::map)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found: " + projectId));
    }

    @Override
    public ProjectResponse findById(long projectId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM projects WHERE id = :id")
                .param("id", projectId)
                .query(ProjectServiceImpl::map)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found: " + projectId));
    }

    @Override
    public List<ProjectResponse> findAll() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM projects ORDER BY created_at DESC, id DESC")
                .query(ProjectServiceImpl::map)
                .list();
    }

    @Override
    public List<ProjectSongResponse> findSongs(long projectId) {
        requireProject(projectId);
        return songsOf(projectId);
    }

    @Override
    @Transactional
    public List<ProjectSongResponse> addSongs(long projectId, List<Long> songIds) {
        requireProject(projectId);
        Set<Long> ids = new TreeSet<>(songIds);
        long existing = jdbc.sql("SELECT count(*) FROM songs WHERE id IN (:ids)")
                .param("ids", ids)
                .query(Long.class)
                .single();
        if (existing != ids.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One or more songs do not exist");
        }
        jdbc.sql("INSERT INTO project_songs (project_id, song_id) "
                        + "SELECT :projectId, id FROM songs WHERE id IN (:ids) ORDER BY id ON CONFLICT DO NOTHING")
                .param("projectId", projectId)
                .param("ids", ids)
                .update();
        return songsOf(projectId);
    }

    private void requireProject(long projectId) {
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM projects WHERE id = :id)")
                .param("id", projectId)
                .query(Boolean.class)
                .single();
        if (!exists) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found: " + projectId);
        }
    }

    @Override
    public void updateSongScript(long projectSongId, String script) {
        int updated = jdbc.sql("UPDATE project_songs SET script = :script WHERE id = :id")
                .param("id", projectSongId)
                .param("script", script)
                .update();
        if (updated == 0) {
            throw projectSongNotFound(projectSongId);
        }
    }

    @Override
    public Optional<String> findSongScript(long projectSongId) {
        // the row is wrapped in an Optional so "no such song" (404) differs from "no script yet" (empty)
        return jdbc.sql("SELECT script FROM project_songs WHERE id = :id")
                .param("id", projectSongId)
                .query((rs, row) -> Optional.ofNullable(rs.getString("script")))
                .optional()
                .orElseThrow(() -> projectSongNotFound(projectSongId));
    }

    private static ResponseStatusException projectSongNotFound(long projectSongId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Project song not found: " + projectSongId);
    }

    @Override
    public ProjectSongRef findProjectSong(long projectSongId) {
        return jdbc.sql("SELECT ps.id, p.id AS project_id, p.name AS project_name, s.name AS song_name, s.movie "
                        + "FROM project_songs ps JOIN projects p ON p.id = ps.project_id "
                        + "JOIN songs s ON s.id = ps.song_id WHERE ps.id = :id")
                .param("id", projectSongId)
                .query((rs, row) -> new ProjectSongRef(rs.getLong("id"), rs.getLong("project_id"),
                        rs.getString("project_name"), rs.getString("song_name"), rs.getString("movie")))
                .optional()
                .orElseThrow(() -> projectSongNotFound(projectSongId));
    }

    private List<ProjectSongResponse> songsOf(long projectId) {
        return jdbc.sql("SELECT ps.id, s.id AS song_id, s.name, s.movie, ps.script FROM project_songs ps "
                        + "JOIN songs s ON s.id = ps.song_id WHERE ps.project_id = :projectId "
                        + "ORDER BY ps.added_at, ps.id")
                .param("projectId", projectId)
                .query((rs, row) -> new ProjectSongResponse(rs.getLong("id"), rs.getLong("song_id"),
                        rs.getString("name"), rs.getString("movie"), rs.getString("script")))
                .list();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ProjectResponse map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new ProjectResponse(rs.getLong("id"), rs.getString("name"), rs.getString("description"),
                rs.getString("opening"), rs.getString("closing"), rs.getString("voice"), rs.getObject("created_at", OffsetDateTime.class));
    }
}
