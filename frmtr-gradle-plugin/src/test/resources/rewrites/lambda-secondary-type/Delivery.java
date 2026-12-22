package model;

import java.util.Queue;

class Delivery {

    Callback callback(Queue<String> queue) {
        return () -> queue.add("Recorded for customers who requested automatic delivery of their monthly transaction summary");
    }
}
