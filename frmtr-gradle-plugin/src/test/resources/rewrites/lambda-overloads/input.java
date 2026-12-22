import java.util.Queue;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Predicate;

class LambdaExample {
    void process(Queue<String> queue, ExecutorService executor) {
        Consumer<String> record = value -> queue.offer("Recorded for customers who requested automatic delivery of their monthly transaction summary: " + value);
        Predicate<String> accept = value -> value.contains(/* exact wording */ "automatic delivery of the monthly transaction summary for their current checking account");
        executor.submit(() -> queue.add("Recorded for customers who requested automatic delivery of their monthly transaction summary"));
        new Delivery(() -> queue.add("Queued for customers who requested automatic delivery of their monthly transaction summary"));
        Predicate<String> shortCheck = value -> value.isBlank();
        // @formatter:off
        Predicate<String> manualCheck = value -> value
            .isBlank();
        // @formatter:on
    }
}
