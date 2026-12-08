package com.wywf.core;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;

// Master switch for noisy per-search logging, on only with -Dwywf.debug=true
public final class WyWFDebug {

    public static final boolean ENABLED = Boolean.getBoolean("wywf.debug");

    public static void configureLogging(String clientLogger) {
        if (ENABLED) {
            Configurator.setLevel("com.wywf", Level.DEBUG);
            Configurator.setLevel("wywf-search", Level.DEBUG);
            Configurator.setLevel("wywf-config", Level.DEBUG);
            Configurator.setLevel("wywf-dict", Level.DEBUG);
        }
        if (ENABLED || !System.getProperty("wywf.relief.trace", "").isBlank()) {
            Configurator.setLevel(clientLogger, Level.DEBUG);
        }
    }

    private WyWFDebug() {}
}
