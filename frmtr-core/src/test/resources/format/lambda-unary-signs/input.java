import java.util.function.IntSupplier;

class LineEnding {

    IntSupplier newlineCodePoint() {
        return () -> + + '\n';
    }
}
