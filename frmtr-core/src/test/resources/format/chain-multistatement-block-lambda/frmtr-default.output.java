import java.util.List;

class ItemCounter {

    long count(List<String> items) {
        return items.stream()
                .map(item -> {
                    log(item);
                    return item;
                })
                .count();
    }
}
