package eu.isygoit.exception;

import eu.isygoit.annotation.MsgLocale;
import org.springframework.http.HttpStatus;

@MsgLocale(value = "plan.error.scenario.not.found", httpStatus = HttpStatus.NOT_FOUND)
public final class PlanScenarioNotFoundException extends ManagedException {

    public PlanScenarioNotFoundException(Long id) {
        super("Planning scenario '" + id + "' was not found");
    }
}
