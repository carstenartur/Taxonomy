package com.taxonomy.export.service;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** The authenticated account performing the download, independent of the requirement author. */
public final class ExportAccount {
    private ExportAccount() {}

    public static String current() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return null;
        var name = auth.getName();
        return name == null || name.isBlank() ? null : name.strip();
    }
}
