package example.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import example.generated.Order;
import java.lang.reflect.Modifier;

public final class ConsumerProbe {
    public static void verify() throws Exception {
        var order = new Order();
        var address = new Order.Address();
        var coordinates = new Order.Address.Coordinates();
        coordinates.setLatitude(51.5);
        address.setCity("London");
        address.setCoordinates(coordinates);
        order.setAddress(address);
        var item = new Order.Item();
        item.setCode("ABC");
        order.getItems().add(item);
        var mapper = new ObjectMapper();
        var copy = mapper.readValue(mapper.writeValueAsString(order), Order.class);
        if (!order.equals(copy)) throw new AssertionError("JSON round trip failed");
        for (Class<?> c : new Class<?>[]{Order.Address.class, Order.Address.Coordinates.class, Order.Item.class}) {
            if (!Modifier.isStatic(c.getModifiers()) || !Modifier.isPublic(c.getModifiers()))
                throw new AssertionError("Expected public static type: " + c);
        }
        try {
            Class.forName("example.generated.Address");
            throw new AssertionError("Unexpected top-level address");
        } catch (ClassNotFoundException expected) { }
    }

    public static void main(String[] args) throws Exception {
        verify();
        System.out.println("Consumer probe passed");
    }
}
