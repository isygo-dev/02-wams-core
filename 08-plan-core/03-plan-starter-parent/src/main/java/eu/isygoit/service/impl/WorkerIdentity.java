package eu.isygoit.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.UUID;

@Component
@Slf4j
public class WorkerIdentity {
    private final String id = createId();

    public String id() {
        return id;
    }

    private String createId() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException exception) {
            log.warn("Could not resolve worker hostname; using 'unknown'", exception);
            host = "unknown";
        }
        if (host.length() > 64) {
            host = host.substring(0, 64);
        }
        return host + ":" + ProcessHandle.current().pid() + ":" + UUID.randomUUID().toString().substring(0, 8);
    }
}
