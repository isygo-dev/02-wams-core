package eu.isygoit.controller;

import eu.isygoit.annotation.InjectExceptionHandler;
import eu.isygoit.com.rest.controller.ResponseFactory;
import eu.isygoit.com.rest.controller.impl.ControllerUtils;
import eu.isygoit.exception.handler.KmsExceptionHandler;
import eu.isygoit.utils.KmsErrorCatalog;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;

/**
 * The error codes of the KMS API with their meaning and how to fix them, for developers.
 */
@RestController
@InjectExceptionHandler(KmsExceptionHandler.class)
@RequestMapping(path = "/api/v1/private/kms/errors")
@Tag(name = "KMS Errors", description = "Catalog of the error codes and how to fix them")
public class ErrorCatalogController extends ControllerUtils {

    @GetMapping
    public ResponseEntity<Collection<KmsErrorCatalog.Entry>> catalog() {
        return ResponseFactory.responseOk(KmsErrorCatalog.all().values());
    }
}
