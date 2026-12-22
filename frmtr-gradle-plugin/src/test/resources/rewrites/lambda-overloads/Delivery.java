import java.util.concurrent.Callable;

class Delivery {

    Delivery(Runnable action) {}

    Delivery(Callable<Boolean> action) {}
}
