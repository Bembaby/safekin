package dev.safekin.service;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.OriginTrackedMapPropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.PlaceholderResolutionException;

/**
 * Stops startup with the name of the variable when a setting file refers to one that has no value. Without
 * this check an empty reference would reach the data source or the origin rules as literal text.
 */
final class RequiredSettings implements EnvironmentPostProcessor {
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        for (var source : environment.getPropertySources()) {
            if (!(source instanceof OriginTrackedMapPropertySource file)) continue;
            for (String name : file.getPropertyNames()) {
                try {
                    environment.getProperty(name);
                } catch (PlaceholderResolutionException missing) {
                    // The value of another setting never enters the message.
                    throw new IllegalStateException("Missing required variable " + missing.getPlaceholder());
                }
            }
        }
    }
}
