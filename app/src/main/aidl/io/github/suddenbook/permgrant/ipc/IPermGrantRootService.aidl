package io.github.suddenbook.permgrant.ipc;

import io.github.suddenbook.permgrant.ipc.IPermGrantProgressCallback;

interface IPermGrantRootService {
    String getEnvironmentInfoJson();
    String listExclusionCandidatesJson();
    String executeRunJson(String configJson, IPermGrantProgressCallback callback);
    void cancelActiveRun();
}
