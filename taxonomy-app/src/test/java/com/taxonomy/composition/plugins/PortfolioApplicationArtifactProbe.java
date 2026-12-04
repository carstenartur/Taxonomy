package com.taxonomy.composition.plugins;

import com.taxonomy.portfolio.service.PortfolioApplicationArtifact;
import com.taxonomy.shared.features.FeatureAssembly;
import org.springframework.boot.system.ApplicationHome;

/** PropertiesLauncher entry point for the packaged distribution contract; does not start application services. */
public class PortfolioApplicationArtifactProbe {
    public static void main(String[] args) {
        var host = new ApplicationHome(FeatureAssembly.class).getSource();
        var portfolio = new ApplicationHome(PortfolioApplicationArtifact.class).getSource();
        if (host == null || portfolio == null || host.equals(portfolio))
            throw new IllegalStateException("Expected physically separate host and portfolio JARs");
        var features = FeatureAssembly.discover(Thread.currentThread().getContextClassLoader());
        var identity = new PackagedPortfolioApplicationArtifact(features).identity();
        System.out.println("PACKAGED_IDENTITY " + (identity == null ? "unavailable" : identity));
    }
}
