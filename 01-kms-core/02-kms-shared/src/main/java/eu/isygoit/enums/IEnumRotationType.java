package eu.isygoit.enums;

/**
 * How a key version was created by a rotation event (US-KMS-042).
 */
public interface IEnumRotationType {

    int STR_ENUM_SIZE = 20;

    enum Types implements IEnum {

        /**
         * Rotation triggered by the scheduled job.
         */
        AUTOMATIC("AUTOMATIC"),

        /**
         * Rotation requested through the API (counts against the on-demand quota).
         */
        ON_DEMAND("ON_DEMAND"),

        /**
         * Key material imported by the customer (BYOK).
         */
        IMPORT("IMPORT");

        private final String meaning;

        Types(String meaning) {
            this.meaning = meaning;
        }

        @Override
        public String meaning() {
            return meaning;
        }
    }
}
