package com.neuedu.reggie;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:employee-filter;MODE=MSSQLServer;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.flyway.enabled=false", "server.servlet.session.persistent=false"
})
class EmployeeListHttpTest {
    private static final String ENDPOINT = "/api/admin/employees";
    private static final String TEST_PASSWORD = "synthetic-test-password";
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    @LocalServerPort int port;
    @Autowired DataSource dataSource;
    @Autowired PasswordEncoder passwords;

    @BeforeEach
    void seed() throws Exception {
        try (Connection connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA IF NOT EXISTS dbo");
            statement.execute("CREATE TABLE IF NOT EXISTS dbo.employee ("
                    + "id BIGINT PRIMARY KEY, username VARCHAR(64), display_name NVARCHAR(64), "
                    + "password_hash VARCHAR(100), enabled BIT NOT NULL)");
            statement.execute("DELETE FROM dbo.employee");
            try (var insert = connection.prepareStatement(
                    "INSERT INTO dbo.employee (id, username, display_name, password_hash, enabled) VALUES (?, ?, ?, ?, ?)")) {
                String passwordHash = passwords.encode(TEST_PASSWORD);
                String[][] rows = {{"test-admin", "Admin Lin"}, {"zhang-san", "Zhang San"},
                        {"zhang-li", "Zhang Li"}, {"li-ming", "Li Ming"}};
                for (int i = 0; i < rows.length; i++) {
                    insert.setInt(1, i + 1);
                    insert.setString(2, rows[i][0]);
                    insert.setString(3, rows[i][1]);
                    insert.setString(4, passwordHash);
                    insert.setBoolean(5, i < 2);
                    insert.addBatch();
                }
                insert.executeBatch();
            }
        }
    }

    @Test
    void listFiltersOverHttpAndPreservesLookupById() throws Exception {
        assertEquals(401, get(ENDPOINT).statusCode());
        var csrfResponse = get("/api/admin/csrf");
        assertEquals(200, csrfResponse.statusCode(), csrfResponse.body());
        var csrf = json.readTree(csrfResponse.body());
        var login = client.send(HttpRequest.newBuilder(url("/api/admin/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header(csrf.path("headerName").asText(), csrf.path("token").asText())
                .POST(HttpRequest.BodyPublishers.ofString("username=test-admin&password=" + TEST_PASSWORD))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(204, login.statusCode(), login.body());

        List<Map<String, Object>> evidence = new ArrayList<>();
        checkList("No filters", "", List.of(1, 2, 3, 4), evidence);
        checkList("Name only", "?name=Zhang", List.of(2, 3), evidence);
        checkList("Status only", "?status=0", List.of(3, 4), evidence);
        checkList("Name and status", "?name=Zhang&status=0", List.of(3), evidence);
        checkList("Blank name", "?name=%20%20", List.of(1, 2, 3, 4), new ArrayList<>());
        checkList("No matches", "?name=Unmatched", List.of(), new ArrayList<>());
        assertEquals(400, get(ENDPOINT + "?status=2").statusCode());
        var detail = get(ENDPOINT + "?id=2");
        assertEquals(200, detail.statusCode(), detail.body());
        assertEquals(2, json.readTree(detail.body()).path("data").path("id").asInt());
        assertEquals(400, get(ENDPOINT + "?id=").statusCode());
        assertEquals(404, get(ENDPOINT + "?id=999").statusCode());

        Path evidenceFile = Path.of("target", "employee-list-http-evidence.json");
        Files.createDirectories(evidenceFile.getParent());
        Files.writeString(evidenceFile, json.writerWithDefaultPrettyPrinter().writeValueAsString(evidence));
    }

    // 2026-12-17 新增：员工批量停用测试。检查选中才更新、不得停用自己、重复请求不再更新。
    @Test
    void batchDisableOnlyChangesRequestedActiveAccounts() throws Exception {
        try (Connection connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE dbo.employee SET enabled = 1 WHERE id IN (3, 4)");
        }

        assertEquals(204, login("test-admin").statusCode());
        assertEquals(403, disable("{\"ids\":[2,3]}", null).statusCode());
        var csrf = json.readTree(get("/api/admin/csrf").body());

        for (String invalid : List.of("{}", "{\"ids\":[]}", "{\"ids\":[0]}", "{\"ids\":[null]}")) {
            assertEquals(400, disable(invalid, csrf).statusCode(), invalid);
        }
        assertEquals(409, disable("{\"ids\":[1,2]}", csrf).statusCode());
        assertEquals(Map.of(1, 1, 2, 1, 3, 1, 4, 1), statuses());

        var first = disable("{\"ids\":[2,3,3,999]}", csrf);
        assertEquals(200, first.statusCode(), first.body());
        var body = json.readTree(first.body());
        assertEquals(200, body.path("code").asInt());
        assertEquals(2, body.path("data").path("updatedCount").asInt(-1));
        assertEquals(Map.of(1, 1, 2, 0, 3, 0, 4, 1), statuses());

        var repeated = disable("{\"ids\":[2,3]}", csrf);
        assertEquals(200, repeated.statusCode(), repeated.body());
        assertEquals(0, json.readTree(repeated.body()).path("data").path("updatedCount").asInt(-1));
        assertEquals(401, login("zhang-san").statusCode());
    }

    private HttpResponse<String> login(String username) throws Exception {
        var csrfResponse = get("/api/admin/csrf");
        assertEquals(200, csrfResponse.statusCode(), csrfResponse.body());
        var csrf = json.readTree(csrfResponse.body());
        return client.send(HttpRequest.newBuilder(url("/api/admin/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header(csrf.path("headerName").asText(), csrf.path("token").asText())
                .POST(HttpRequest.BodyPublishers.ofString("username=" + username + "&password=" + TEST_PASSWORD))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> disable(String data, JsonNode csrf) throws Exception {
        var request = HttpRequest.newBuilder(url(ENDPOINT + "/batch-disable"))
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(data));
        if (csrf != null) {
            request.header(csrf.path("headerName").asText(), csrf.path("token").asText());
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Map<Integer, Integer> statuses() throws Exception {
        var response = get(ENDPOINT);
        assertEquals(200, response.statusCode(), response.body());
        Map<Integer, Integer> statuses = new LinkedHashMap<>();
        for (JsonNode employee : json.readTree(response.body()).path("data")) {
            statuses.put(employee.path("id").asInt(), employee.path("status").asInt());
        }
        return statuses;
    }

    private void checkList(String title, String query, List<Integer> expected, List<Map<String, Object>> evidence)
            throws Exception {
        var response = get(ENDPOINT + query);
        assertEquals(200, response.statusCode(), response.body());
        JsonNode envelope = json.readTree(response.body());
        assertEquals(200, envelope.path("code").asInt());
        var data = envelope.path("data");
        assertTrue(data.isArray(), response.body());
        List<Integer> ids = new ArrayList<>();
        for (JsonNode employee : data) {
            int id = employee.path("id").asInt();
            ids.add(id);
            assertEquals(id < 3 ? 1 : 0, employee.path("status").asInt(-1), employee.toString());
            assertFalse(employee.has("passwordHash"));
            assertFalse(employee.has("password_hash"));
        }
        assertEquals(expected, ids, response.body());
        Map<String,Object> entry = new LinkedHashMap<>();
        entry.put("title", title);
        entry.put("request", "GET " + ENDPOINT + query);
        entry.put("httpStatus", response.statusCode());
        entry.put("response", envelope);
        evidence.add(entry);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(url(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI url(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
