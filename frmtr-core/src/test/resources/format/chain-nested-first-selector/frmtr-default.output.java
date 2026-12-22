class SessionCache {

    void loadsFromRegistry() {
        cache.loadText(
                    resourceRegistry.resolveMandatoryResourceAsInputStream(
                        context,
                        "org/example/registry/session/expected-owner.json"
                    )
                )
                .trim()
                .persist();
    }

    void reloadsFromRegistry() {
        cache.loadText(
                    resourceRegistry.resolveMandatoryResourceAsInputStream(
                        context,
                        "org/example/registry/session/expected-owner.json"
                    )
                )
                .trim()
                .persist();
    }
}
