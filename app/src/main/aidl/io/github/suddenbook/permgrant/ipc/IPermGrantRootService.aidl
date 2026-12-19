package io.github.suddenbook.permgrant.ipc;

import io.github.suddenbook.permgrant.ipc.IPermGrantRunListener;

/**
 * Contract between the UI process and the uid 0 service.
 *
 * Replies of unbounded size leave through a pipe the caller supplies: the service writes one JSON envelope to the
 * sink and closes it, so a transfer never depends on the size limit of a Binder transaction.
 */
interface IPermGrantRootService {
    String getEnvironmentInfoJson();

    /** Returns at once; the list of installed packages arrives through the sink. */
    void writeExclusionCandidates(in ParcelFileDescriptor sink);

    /** Returns at once, false when another run is active; otherwise the outcome arrives through reportSink. */
    boolean startRun(int runId, String configJson, in ParcelFileDescriptor reportSink, IPermGrantRunListener listener);

    /** Stops the run with this id only, whether the request arrives before or after that run has started. */
    void cancelRun(int runId);
}
