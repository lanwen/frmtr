package demo;

import java.util.function.Supplier;

class OrderStatus {

    Supplier<String> description(int priority) {
        return switch (priority) {
            case 0 -> () -> "pending";
            default -> {
                yield () -> {
                    return describe(
                        "awaiting confirmation",
                        "customer notification",
                        "warehouse pickup"
                    );
                };
            }
        };
    }
    // @formatter:off
    Supplier<String> raw() {
        // @formatter:on
        return () -> describe(
            "ready for dispatch", "customer notification",
            "store pickup");
    }
    String rawStatus(int priority) {
        return switch (priority) {
            default -> describe(
                "ready for dispatch", "customer notification",
                "store pickup");
        };
    }
    // @formatter:on

    String describe(String first, String second, String third) { return first + second + third; }
}
