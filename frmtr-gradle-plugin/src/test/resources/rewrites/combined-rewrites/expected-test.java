package demo;

class OrderStatusTest {

    int statusCode(OrderStatus status) {
        return status.description(0).get().length();
    }
}
