package com.ayojon.controller;

import com.ayojon.model.CollectionRepository;
import com.ayojon.model.TrendingEvent;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/*
 * F8 trending events: upcoming published events ranked by how many different users saved them in
 * the last 7 days (any collection). Needs a login, like the rest of /api/events.
 */
@RestController
public class TrendingController {
    static final int TRENDING_LIMIT = 12;

    private final CollectionRepository collections;

    public TrendingController(CollectionRepository collections) {
        this.collections = collections;
    }

    @GetMapping("/api/events/trending")
    public List<TrendingEvent> trending() {
        return collections.trending(TRENDING_LIMIT);
    }
}
