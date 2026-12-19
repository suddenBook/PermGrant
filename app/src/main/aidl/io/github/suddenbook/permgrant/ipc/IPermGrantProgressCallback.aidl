package io.github.suddenbook.permgrant.ipc;

oneway interface IPermGrantProgressCallback {
    void onProgressJson(String progressJson);
}
