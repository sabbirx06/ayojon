package com.ayojon.model;

import java.time.LocalDateTime;

/**
 * An event saved in a collection. If the event is no longer published (for example the
 * organizer cancelled it), available is false and event is null, so only its title is shown.
 */
public record SavedEvent(int eventId, String title, boolean available, LocalDateTime savedAt, EventSummary event) {}
