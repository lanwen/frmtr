import java.util.List;
import java.util.function.Predicate;

class LambdaExample {
    void process(List<String> labels) {
        Predicate<String> accept = value -> labels.getFirst().contains("automatic delivery of the monthly transaction summary for their current checking account");
    }
}
