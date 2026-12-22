class LeaseClient {

    void renew() {
        if (ready) {
            stub.get(Request.newBuilder().setLease(UUID.randomUUID().toString()).build()).block(Duration.ofSeconds(10));
            stub.get(Request.newBuilder().setLeaseId(UUID.randomUUID().toString()).build())
                    .block(Duration.ofSeconds(5));
            if (enabled) {
                stub.get(Request.newBuilder().setId(UUID.randomUUID().toString()).build()).block(Duration.ofSeconds(5));
                stub.get(Request.newBuilder().setKey(UUID.randomUUID().toString()).build())
                        .block(Duration.ofSeconds(5));
                if (reachable) {
                    rpc.get(Body.newBuilder().setId(UUID.randomUUID().toString()).build()).block(Duration.ofSeconds(5));
                    rpc.get(Query.newBuilder().setId(UUID.randomUUID().toString()).build())
                            .block(Duration.ofSeconds(5));
                }
            }
        }
    }
}
