package io.github.suddenbook.permgrant.ipc;

/** Receives the progress of a run; every call names its run, so the receiver can drop calls for any other run. */
oneway interface IPermGrantRunListener {
    void onProgress(int runId, int stageIndex, int totalStages, int stageOrdinal, int userId, int processed, int total);
}
