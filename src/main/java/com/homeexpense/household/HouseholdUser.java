package com.homeexpense.household;

import java.util.List;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

/** The signed-in person: who they are and which household's records they may use. */
public class HouseholdUser extends User {

    private static final long serialVersionUID = 1L;

    private final long userId;
    private final long householdId;
    private final String displayName;
    private final String passwordFingerprint;

    public HouseholdUser(AccountStore.UserRecord record) {
        super(record.email(), record.passwordHash(), List.of(new SimpleGrantedAuthority("ROLE_USER")));
        this.userId = record.id();
        this.householdId = record.householdId();
        this.displayName = record.name();
        this.passwordFingerprint = fingerprint(record.passwordHash());
    }

    /** A fingerprint of the password this session was opened with. Spring wipes the password itself after sign-in. */
    public String getPasswordFingerprint() {
        return passwordFingerprint;
    }

    public static String fingerprint(String passwordHash) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(String.valueOf(passwordHash).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public long getUserId() {
        return userId;
    }

    public long getHouseholdId() {
        return householdId;
    }

    public String getDisplayName() {
        return displayName;
    }
}
