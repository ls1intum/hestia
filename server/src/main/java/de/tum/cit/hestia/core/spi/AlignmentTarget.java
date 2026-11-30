package de.tum.cit.hestia.core.spi;

import de.tum.cit.hestia.core.DomainModule;
import java.util.Objects;

/** An object of a domain module that alignment links point at (e.g. an exam task). */
public record AlignmentTarget(DomainModule module, String targetType, String targetId) {

    public AlignmentTarget {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(targetType, "targetType");
        Objects.requireNonNull(targetId, "targetId");
    }
}
