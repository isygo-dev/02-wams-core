package eu.isygoit.service.impl;

import jakarta.validation.constraints.NotNull;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ParameterSchemaGenerator {

    private ParameterSchemaGenerator() {
    }

    static Map<String, Object> schema(Class<?> type) {
        return type == null || type == Void.class
                ? objectSchema(Map.of(), List.of())
                : schema((Type) type, Set.of());
    }

    private static Map<String, Object> schema(Type type, Set<Class<?>> parents) {
        Class<?> raw = rawType(type);
        if (raw == null) {
            return Map.of("type", "object");
        }
        if (raw.isArray()) {
            return Map.of("type", "array", "items", schema(raw.getComponentType(), parents));
        }
        if (Collection.class.isAssignableFrom(raw)) {
            Type itemType = type instanceof ParameterizedType parameterized
                    ? parameterized.getActualTypeArguments()[0] : Object.class;
            return Map.of("type", "array", "items", schema(itemType, parents));
        }
        if (Map.class.isAssignableFrom(raw)) {
            Type valueType = type instanceof ParameterizedType parameterized
                    ? parameterized.getActualTypeArguments()[1] : Object.class;
            return Map.of("type", "object", "additionalProperties", schema(valueType, parents));
        }
        if (raw.isRecord()) {
            if (parents.contains(raw)) {
                return Map.of("type", "object");
            }
            Map<String, Object> properties = new LinkedHashMap<>();
            List<String> required = new ArrayList<>();
            Set<Class<?>> nextParents = new java.util.HashSet<>(parents);
            nextParents.add(raw);
            for (RecordComponent component : raw.getRecordComponents()) {
                properties.put(component.getName(), schema(component.getGenericType(), nextParents));
                if (component.getType().isPrimitive() || component.isAnnotationPresent(NotNull.class)) {
                    required.add(component.getName());
                }
            }
            return objectSchema(properties, required);
        }
        if (raw.isEnum()) {
            return Map.of("type", "string",
                    "enum", java.util.Arrays.stream(raw.getEnumConstants()).map(Object::toString).toList());
        }
        if (raw == String.class || raw == Character.class || raw == char.class) {
            return Map.of("type", "string");
        }
        if (raw == Boolean.class || raw == boolean.class) {
            return Map.of("type", "boolean");
        }
        if (Number.class.isAssignableFrom(raw) || raw.isPrimitive()) {
            return Map.of("type", raw == Float.class || raw == Double.class
                    || raw == float.class || raw == double.class ? "number" : "integer");
        }
        if (TemporalAccessor.class.isAssignableFrom(raw)) {
            return Map.of("type", "string", "format", "date-time");
        }
        if (raw == Object.class) {
            return Map.of("type", "object");
        }
        return Map.of("type", "string");
    }

    private static Map<String, Object> objectSchema(Map<String, Object> properties, List<String> required) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "object");
        result.put("properties", properties);
        result.put("additionalProperties", false);
        if (!required.isEmpty()) {
            result.put("required", List.copyOf(required));
        }
        return result;
    }

    private static Class<?> rawType(Type type) {
        if (type instanceof Class<?> value) {
            return value;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> value) {
            return value;
        }
        return null;
    }
}
