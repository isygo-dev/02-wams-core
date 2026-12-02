package eu.isygoit.solver;

import eu.isygoit.enums.IEnumEnforcement;

/**
 * Which enforcement modes one engine formulation implements: hard, soft, relaxable. The capability matrix is the
 * intersection of the family's semantic support and the contributor's formulation support.
 *
 * @param hard      STRICTLY_REQUIRED / CONFIGURABLE_HARD are implemented
 * @param soft      SOFT is implemented
 * @param relaxable RELAXABLE_WITH_AUTHORIZATION is implemented
 */
public record EnforcementSupport(boolean hard, boolean soft, boolean relaxable) {

    public static final EnforcementSupport HARD_ONLY = new EnforcementSupport(true, false, false);
    public static final EnforcementSupport ALL = new EnforcementSupport(true, true, true);
    public static final EnforcementSupport NONE = new EnforcementSupport(false, false, false);

    /**
     * @return the component-wise AND of this and {@code other}
     */
    public EnforcementSupport and(EnforcementSupport other) {
        return new EnforcementSupport(hard && other.hard, soft && other.soft, relaxable && other.relaxable);
    }

    /**
     * @param enforcement constraint enforcement, null treated as hard
     * @return whether this support covers the enforcement mode
     */
    public boolean supports(IEnumEnforcement.Types enforcement) {
        if (enforcement == IEnumEnforcement.Types.SOFT) {
            return soft;
        }
        if (enforcement == IEnumEnforcement.Types.RELAXABLE_WITH_AUTHORIZATION) {
            return relaxable;
        }
        return hard;
    }
}
