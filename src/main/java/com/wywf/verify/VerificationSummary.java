package com.wywf.verify;

import java.util.List;

public record VerificationSummary(Status status, int spawnX, int spawnY, int spawnZ,
                                  List<String> evidence, String note, List<VerifiedAnchor> anchors) {
    public enum Status { BOOTING, VERIFYING, PASS, FAIL, PARTIAL, ERROR, CANCELLED, JOINED }
    public VerificationSummary(Status status, int spawnX, int spawnY, int spawnZ,
                               List<String> evidence, String note) {
        this(status, spawnX, spawnY, spawnZ, evidence, note, List.of());
    }

    public VerificationSummary {
        evidence = List.copyOf(evidence);
        // history written before anchors were stored has no value for this field
        anchors = anchors == null ? List.of() : List.copyOf(anchors);
    }
    public boolean terminal() { return status != Status.BOOTING && status != Status.VERIFYING; }
}
