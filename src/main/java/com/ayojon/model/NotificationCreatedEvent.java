package com.ayojon.model;

/** Application event published whenever a follower notification is created. */
public record NotificationCreatedEvent(Notification notification) {}
