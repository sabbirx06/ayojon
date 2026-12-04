package com.ayojon.model;

import java.util.List;
import java.util.Map;

/** Aggregated ratings, current-user review eligibility, and published reviews for an event. */
public record ReviewSummary(double averageRating, int totalReviews,
                            Map<Integer, Integer> ratingCounts,
                            boolean canReview, boolean hasReviewed,
                            List<Review> reviews) {}
