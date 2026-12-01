package eu.isygoit.repository;

import eu.isygoit.model.PlanScenario;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PlanScenarioRepository extends JpaRepository<PlanScenario, Long> {

    Optional<PlanScenario> findByIdAndTenant(Long id, String tenant);
}
