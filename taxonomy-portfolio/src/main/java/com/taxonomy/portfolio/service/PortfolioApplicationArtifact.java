package com.taxonomy.portfolio.service;

/** Stable identity of the executing packaged host and its installed startup features. */
@FunctionalInterface
public interface PortfolioApplicationArtifact {
    String identity();
}
