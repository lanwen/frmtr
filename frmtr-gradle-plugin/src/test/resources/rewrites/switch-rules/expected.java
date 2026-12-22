package demo;

class OrderStatus {

    String description(int priority) {
        return switch (priority) {
            case 0 -> "pending";
            /* order details */
            default -> {
                yield describe(
                    "awaiting confirmation",
                    "customer notification",
                    "warehouse pickup"
                );
            }
        };
    }

    void notifyCustomer(int priority) {
        switch (priority) {
            default -> {
                describe(
                    "awaiting confirmation",
                    "customer notification",
                    "warehouse pickup"
                );
            }
        }
    }

    int statusCode(DeliveryStage stage) {
        return switch (stage) {
            case AWAITING_CUSTOMER_CONFIRMATION,
                    PREPARING_FOR_WAREHOUSE_PICKUP -> {
                yield 0;
            }
            default -> {
                throw new IllegalStateException(
                    describe(
                        "unexpected delivery",
                        "dispatch failure",
                        "warehouse pickup"
                    )
                );
            }
        };
    }

    enum DeliveryStage {
        AWAITING_CUSTOMER_CONFIRMATION,
        PREPARING_FOR_WAREHOUSE_PICKUP,
        READY_FOR_DISPATCH,
    }

    String describe(String a, String b, String c) {
        return a + b + c;
    }
}
