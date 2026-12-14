package com.careflow;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "careflow.demo.enabled", havingValue = "false")
class PublicSample implements ApplicationRunner {
    private final WorkspaceService workspaces;

    PublicSample(WorkspaceService workspaces) {
        this.workspaces = workspaces;
    }

    @Override
    public void run(ApplicationArguments args) {
        workspaces.seedPublicPreview();
    }
}
