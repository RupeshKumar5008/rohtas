package in.rohtas.fire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

record ExpoTicket(String status, String ticketId) {}

@Component
class ExpoPushGateway {
    private static final URI SEND_URI = URI.create("https://exp.host/--/api/v2/push/send");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper mapper;
    private final String accessToken;

    ExpoPushGateway(ObjectMapper mapper, @Value("${app.expo-access-token:}") String accessToken) {
        this.mapper = mapper;
        this.accessToken = accessToken;
    }

    List<ExpoTicket> send(List<FarmerAlertDelivery> deliveries, Map<Long, String> tokens,
                          String title, String body, long alertId, int version) {
        List<ExpoTicket> tickets = new ArrayList<>(Collections.nCopies(deliveries.size(), new ExpoTicket("FAILED", null)));
        for (int offset = 0; offset < deliveries.size(); offset += 100) {
            List<FarmerAlertDelivery> batch = deliveries.subList(offset, Math.min(offset + 100, deliveries.size()));
            List<Map<String, Object>> messages = new ArrayList<>();
            for (FarmerAlertDelivery delivery : batch) {
                String token = tokens.get(delivery.subscriptionId);
                if (token == null) {
                    messages.add(Map.of("to", ""));
                    continue;
                }
                messages.add(Map.of("to", token, "title", title, "body", body, "sound", "default",
                    "data", Map.of("alertId", alertId, "version", version)));
            }
            try {
                HttpRequest.Builder request = HttpRequest.newBuilder(SEND_URI).timeout(Duration.ofSeconds(15))
                    .header("Accept", "application/json").header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(messages)));
                if (!accessToken.isBlank()) request.header("Authorization", "Bearer " + accessToken);
                HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 200 || response.statusCode() >= 300) continue;
                JsonNode root = mapper.readTree(response.body());
                JsonNode data = root.path("data");
                for (int i = 0; i < batch.size(); i++) {
                    JsonNode ticket = data.isArray() ? data.path(i) : data;
                    if ("ok".equals(ticket.path("status").asText())) {
                        tickets.set(offset + i, new ExpoTicket("EXPO_ACCEPTED", ticket.path("id").asText(null)));
                    } else if (ticket.has("status")) {
                        tickets.set(offset + i, new ExpoTicket("FAILED", null));
                    }
                }
            } catch (Exception ignored) {
                // The dashboard reports this as an unconfirmed push, without logging recipient tokens.
            }
        }
        return tickets;
    }
}
