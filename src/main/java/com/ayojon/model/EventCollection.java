package com.ayojon.model;

/**
 * One of a user's collections (F9). Every user has exactly one wishlist: a private collection
 * that the ♡ Bookmark buttons save to. All other collections are custom ones the user named.
 */
public record EventCollection(int id, String name, boolean isPrivate, boolean wishlist, int eventCount) {}
