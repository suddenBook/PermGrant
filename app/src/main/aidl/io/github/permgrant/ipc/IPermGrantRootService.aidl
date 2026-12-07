package io.github.permgrant.ipc;

import io.github.permgrant.ipc.IPermGrantProgressCallback;

interface IPermGrantRootService {
    String getEnvironmentInfoJson();
    String listExclusionCandidatesJson();
    String executeRunJson(String configJson, IPermGrantProgressCallback callback);
    void cancelActiveRun();
}
