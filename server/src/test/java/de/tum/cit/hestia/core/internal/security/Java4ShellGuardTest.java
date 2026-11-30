package de.tum.cit.hestia.core.internal.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class Java4ShellGuardTest {

    private static final Runtime.Version OPEN = Runtime.Version.parse("21.0.13+9");
    private static final Runtime.Version FIXED = Runtime.Version.parse("21.0.13.1+2");

    @Test
    void openJvmWithTheIntrinsicOnIsRefusedOnADeployTarget() {
        assertThatThrownBy(() -> Java4ShellGuard.check("Production", OPEN, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CVE-2026-114938");
        assertThatThrownBy(() -> Java4ShellGuard.check("Staging", OPEN, true))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void openJvmWithTheIntrinsicOffStarts() {
        assertThatCode(() -> Java4ShellGuard.check("Production", OPEN, false)).doesNotThrowAnyException();
    }

    @Test
    void fixedJvmStartsEvenWithTheIntrinsicOn() {
        assertThatCode(() -> Java4ShellGuard.check("Production", FIXED, true)).doesNotThrowAnyException();
    }

    @Test
    void localDevelopmentIsNotChecked() {
        assertThatCode(() -> Java4ShellGuard.check(null, OPEN, true)).doesNotThrowAnyException();
        assertThatCode(() -> Java4ShellGuard.check(" ", OPEN, true)).doesNotThrowAnyException();
    }

    @Test
    void onlyTheTwentyOneLineFromTheFixOnCountsAsFixed() {
        assertThat(Java4ShellGuard.isFixed(Runtime.Version.parse("21.0.13.1+2"))).isTrue();
        assertThat(Java4ShellGuard.isFixed(Runtime.Version.parse("21.0.14+7"))).isTrue();
        assertThat(Java4ShellGuard.isFixed(Runtime.Version.parse("21.0.13+9"))).isFalse();
        assertThat(Java4ShellGuard.isFixed(Runtime.Version.parse("21.0.6+7"))).isFalse();
        assertThat(Java4ShellGuard.isFixed(Runtime.Version.parse("25.0.2+10"))).isFalse();
        // An early-access build sorts before the release it leads up to: not the fix.
        assertThat(Java4ShellGuard.isFixed(Runtime.Version.parse("21.0.13.1-ea"))).isFalse();
        assertThat(Java4ShellGuard.isFixed(Runtime.Version.parse("21.0.13.1-ea+1"))).isFalse();
    }

    /**
     * Fail closed: only the 21 line is known to carry the fix, so every other feature release counts
     * as open, even one numbered like a patched build (25.0.5.1, 27.0.1.1). Moving the server to
     * another JDK line means looking up that line's fixed version and adding it to the guard; until
     * then a deployment must keep the intrinsic off.
     */
    @Test
    void otherFeatureReleasesCountAsOpen() {
        for (String version : new String[] {"22", "22.0.2+9", "25.0.5.1", "25.0.5.1+3", "27.0.1.1"}) {
            Runtime.Version parsed = Runtime.Version.parse(version);
            assertThat(Java4ShellGuard.isFixed(parsed)).as(version).isFalse();
            assertThatThrownBy(() -> Java4ShellGuard.check("Production", parsed, true)).as(version)
                    .isInstanceOf(IllegalStateException.class);
            assertThatCode(() -> Java4ShellGuard.check("Production", parsed, false)).as(version)
                    .doesNotThrowAnyException();
        }
    }
}
