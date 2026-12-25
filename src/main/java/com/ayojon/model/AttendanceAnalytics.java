package com.ayojon.model;

import java.util.List;

/** Personalized attendance summary and monthly trend counts for one user (F20). */
public record AttendanceAnalytics(
        long totalAttended,
        List<NamedCount> topCategories,
        List<NamedCount> topAreas,
        List<MonthlyCount> monthlyTrends) {
    public record NamedCount(String name, long count) {}

    public record MonthlyCount(String month, long count) {}
}
