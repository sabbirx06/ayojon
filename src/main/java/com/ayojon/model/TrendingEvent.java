package com.ayojon.model;

/** F8: an upcoming published event and how many different users saved it in the last 7 days. */
public record TrendingEvent(int rank, int weeklySaves, EventSummary event) {}
