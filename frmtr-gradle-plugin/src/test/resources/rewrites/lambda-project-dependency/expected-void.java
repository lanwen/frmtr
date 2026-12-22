import java.util.Queue;
import model.Callback;

class LambdaExample {

    Callback callback(Queue<String> queue) {
        return () -> {
            queue.add("Recorded for customers who requested automatic delivery of their monthly transaction summary");
        };
    }
}
