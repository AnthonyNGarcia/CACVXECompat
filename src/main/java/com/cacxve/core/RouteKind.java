package com.cacxve.core;

import java.util.Locale;

/** What a dock's selected route points at: a village trade dock or another player's market offer. */
public enum RouteKind
{
    VILLAGE,
    PLAYER;

    public String id()
    {
        return name().toLowerCase(Locale.ROOT);
    }

    public static RouteKind parse(String id)
    {
        return "player".equalsIgnoreCase(id) ? PLAYER : VILLAGE;
    }
}
