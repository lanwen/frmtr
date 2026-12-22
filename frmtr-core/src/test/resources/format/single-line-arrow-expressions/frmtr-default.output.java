package demo;

import java.util.List;
import java.util.function.Predicate;

class NeedBraces {

    String text(Kind kind, String left, String right) {
        return switch (kind) {
            case PREVIEW -> left.trim()
                    .concat(right)
                    .concat(left)
                    .concat(right)
                    .concat(left)
                    .concat(right)
                    .concat(left)
                    .concat(right);
            case COMPLETE -> "complete";
        };
    }

    boolean find(List<String> events) {
        return events.stream()
                .filter(event -> event.equalsIgnoreCase(
                        "com.example.fulfillment.shipment.customerDeliveryWindowRecalculated"
                ))
                .findFirst()
                .isPresent();
    }

    Predicate<String> eventMatcher() {
        return event -> event.trim().equalsIgnoreCase(
            "com.example.fulfillment.shipment.customerDeliveryWindowRecalculated"
        );
    }

    void subscribe(List<Predicate<String>> matchers) {
        Predicate<String> matcher = event -> event.trim()
                .equalsIgnoreCase(
                    "com.example.fulfillment.shipment.customerDeliveryWindowRecalculated"
                );
        matchers.add(matcher);
        matchers.add(event -> event.equalsIgnoreCase(
                "com.example.fulfillment.shipment.customerDeliveryWindowCancelled"
        ));
    }

    Predicate<String> documentedMatcher() {
        return event ->
            event
                    // Keep the full event name for replay.
                    .equalsIgnoreCase(
                        "com.example.fulfillment.shipment.customerDeliveryWindowRecalculated"
                    );
    }

    Predicate<String> messageMatcher() {
        return message -> message.equals(
                """
                Shipment confirmed.
                Customer notified.
                """
        );
    }

    Runnable replay(List<String> events) {
        return () -> events.forEach(event -> { System.out.println(event); });
    }

    enum Kind {
        PREVIEW,
        COMPLETE,
    }
}
