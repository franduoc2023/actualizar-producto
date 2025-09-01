package com.funciones.actualizarproducto;

import com.microsoft.azure.functions.*;
import com.microsoft.azure.functions.annotation.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.sql.*;
import java.util.*;


public class ActualizarProductoFunction {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static class UpdateReq {
        @JsonProperty("nombre") public String nombre;
        @JsonProperty("precio") public Double precio;
        @JsonProperty("activo") public String activo; 
    }

    public static class ProductoOut {
        public Long id; public String nombre; public String sku; public Double precio; public String activo;
        public ProductoOut(Long id, String nombre, String sku, Double precio, String activo) {
            this.id = id; this.nombre = nombre; this.sku = sku; this.precio = precio; this.activo = activo;
        }
    }

    @FunctionName("actualizarProducto")
    public HttpResponseMessage run(
            @HttpTrigger(
                    name = "req",
                    methods = {HttpMethod.PUT},
                    authLevel = AuthorizationLevel.ANONYMOUS,
                    route = "productos/actualizar/{id}"
            ) HttpRequestMessage<Optional<String>> request,
            @BindingName("id") String id,
            final ExecutionContext context) {

        try {

            long pid;
            try { pid = Long.parseLong(id); }
            catch (NumberFormatException nfe) {
                return bad(request, "id debe ser numérico");
            }


            String body = request.getBody().orElse("");
            if (body.isBlank()) return bad(request, "Body vacío");
            UpdateReq dto = MAPPER.readValue(body, UpdateReq.class);


            if (dto.nombre == null && dto.precio == null && dto.activo == null) {
                return bad(request, "Envía al menos un campo: nombre, precio o activo");
            }
            if (dto.nombre != null && dto.nombre.isBlank()) return bad(request, "nombre no puede ser vacío");
            if (dto.precio != null && dto.precio < 0) return bad(request, "precio debe ser >= 0");
            if (dto.activo != null && !dto.activo.matches("(?i)[sn]")) return bad(request, "activo debe ser 'S' o 'N'");


            String tnsAdmin = System.getenv("TNS_ADMIN");
            if (tnsAdmin != null && !tnsAdmin.isBlank()) {
                System.setProperty("oracle.net.tns_admin", tnsAdmin);
            }

            String url  = getenvOrThrow("DB_URL");
            String usr  = getenvOrThrow("DB_USER");
            String pwd  = getenvOrThrow("DB_PASS");

            int updated;
            try (Connection conn = DriverManager.getConnection(url, usr, pwd)) {

                StringBuilder sql = new StringBuilder("UPDATE PRODUCTO SET ");
                List<Object> params = new ArrayList<>();
                if (dto.nombre != null) { sql.append("NOMBRE = ?, "); params.add(dto.nombre.trim()); }
                if (dto.precio != null) { sql.append("PRECIO = ?, "); params.add(dto.precio); }
                if (dto.activo != null) { sql.append("ACTIVO = ?, "); params.add(dto.activo.toUpperCase()); }

                sql.setLength(sql.length() - 2);
                sql.append(" WHERE ID = ?");
                params.add(pid);

                try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                    for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
                    updated = ps.executeUpdate();
                }

                if (updated == 0) {
                    return request.createResponseBuilder(HttpStatus.NOT_FOUND)
                            .header("Content-Type", "application/json")
                            .body("{\"error\":\"Producto no encontrado\"}")
                            .build();
                }

                String q = "SELECT ID, NOMBRE, SKU, PRECIO, ACTIVO FROM PRODUCTO WHERE ID = ?";
                try (PreparedStatement ps = conn.prepareStatement(q)) {
                    ps.setLong(1, pid);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        ProductoOut out = new ProductoOut(
                                rs.getLong("ID"), rs.getString("NOMBRE"),
                                rs.getString("SKU"), rs.getDouble("PRECIO"),
                                rs.getString("ACTIVO")
                        );
                        return json(request, HttpStatus.OK, out);
                    }
                }
            }

        } catch (Exception e) {
            String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
            return request.createResponseBuilder(HttpStatus.INTERNAL_SERVER_ERROR)
                    .header("Content-Type", "application/json")
                    .body("{\"error\":\"" + escape(msg) + "\"}")
                    .build();
        }
    }

    private static <T> HttpResponseMessage json(HttpRequestMessage<?> req, HttpStatus status, T obj) throws Exception {
        return req.createResponseBuilder(status)
                .header("Content-Type", "application/json")
                .body(MAPPER.writeValueAsString(obj))
                .build();
    }
    private static HttpResponseMessage bad(HttpRequestMessage<?> req, String msg) {
        return req.createResponseBuilder(HttpStatus.BAD_REQUEST)
                .header("Content-Type", "application/json")
                .body("{\"error\":\"" + escape(msg) + "\"}")
                .build();
    }
    private static String getenvOrThrow(String k) {
        String v = System.getenv(k);
        if (v == null || v.isBlank()) throw new IllegalStateException("Falta variable de entorno: " + k);
        return v;
    }
    private static String escape(String s) { return s == null ? "" : s.replace("\"","\\\""); }
}
