package eu.isygoit.model.converter;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * JPA converter that stores secret byte columns protected by the master key (see {@link KeyMaterialProtector}).
 * The entity API is unchanged: the attribute always holds the clear value.
 */
@Converter
public class KeyMaterialConverter implements AttributeConverter<byte[], byte[]> {

    @Override
    public byte[] convertToDatabaseColumn(byte[] attribute) {
        return KeyMaterialProtector.protect(attribute);
    }

    @Override
    public byte[] convertToEntityAttribute(byte[] dbData) {
        return KeyMaterialProtector.unprotect(dbData);
    }
}
