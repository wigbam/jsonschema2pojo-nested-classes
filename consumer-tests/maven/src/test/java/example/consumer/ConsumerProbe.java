package example.consumer;

import java.lang.reflect.Modifier;

import com.fasterxml.jackson.databind.ObjectMapper;

import example.generated.Order;

/** Plain Java 8 so it also runs with jsonschema2pojo 1.2.x on a Java 8 JVM. */
public final class ConsumerProbe {
    public static void verify() throws Exception {
        Order order = new Order();
        Order.Address address = new Order.Address();
        Order.Address.Coordinates coordinates = new Order.Address.Coordinates();
        coordinates.setLatitude(51.5);
        address.setCity("London");
        address.setCoordinates(coordinates);
        order.setAddress(address);
        Order.Item item = new Order.Item();
        item.setCode("ABC");
        order.getItems().add(item);
        ObjectMapper mapper = new ObjectMapper();
        Order copy = mapper.readValue(mapper.writeValueAsString(order), Order.class);
        if (!order.equals(copy))
            throw new AssertionError("JSON round trip failed");
        for (Class<?> c : new Class<?>[] { Order.Address.class, Order.Address.Coordinates.class, Order.Item.class }) {
            if (!Modifier.isStatic(c.getModifiers()) || !Modifier.isPublic(c.getModifiers()))
                throw new AssertionError("Expected public static type: " + c);
        }
        try {
            Class.forName("example.generated.Address");
            throw new AssertionError("Unexpected top-level address");
        } catch (ClassNotFoundException expected) {
        }
    }

    public static void main(String[] args) throws Exception {
        verify();
        System.out.println("Consumer probe passed");
    }
}
