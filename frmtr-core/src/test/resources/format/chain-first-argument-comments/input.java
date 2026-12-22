class RegistrationTest {

    void verifiesRegistration(Registry registry, Entry expected) {
        verify(registry).register(
            // The registry assigns the ID during registration.
            // Compare only the fields supplied by the caller.
            argThat(entry -> entry.withId(null).withTimestamp(expected.timestamp()).equals(expected)),
            any()
        );
    }

    void sendsHeartbeat(Service service) {
        target(service).send(
            "The gateway publishes a heartbeat after it reconnects to the primary event stream.",
            /* Use the default heartbeat deadline. */
            null
        );
    }
}
