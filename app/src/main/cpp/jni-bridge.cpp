#include <jni.h>

#include "luau_engine.h"

#include <cmath>
#include <string>
#include <utility>
#include <vector>

namespace
{
std::string jsonNumber(float value)
{
    return std::isfinite(value) ? std::to_string(value) : "0";
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_devartaqua_luauplayground_LuauRunner_runNative(
        JNIEnv* environment, jclass, jstring source, jintArray breakpointLines,
        jobjectArray moduleNames, jobjectArray moduleSources)
{
    if (!source)
        return environment->NewStringUTF("Error: script is empty.");

    const char* sourceChars = environment->GetStringUTFChars(source, nullptr);
    if (!sourceChars)
        return nullptr;

    std::vector<int> breakpoints;
    if (breakpointLines)
    {
        const jsize count = environment->GetArrayLength(breakpointLines);
        std::vector<jint> values(static_cast<size_t>(count));
        environment->GetIntArrayRegion(breakpointLines, 0, count, values.data());
        breakpoints.assign(values.begin(), values.end());
    }
    std::vector<std::pair<std::string, std::string>> modules;
    if (moduleNames && moduleSources)
    {
        const jsize count = environment->GetArrayLength(moduleNames);
        for (jsize index = 0; index < count; ++index)
        {
            auto name = static_cast<jstring>(environment->GetObjectArrayElement(
                    moduleNames, index));
            auto moduleSource = static_cast<jstring>(environment->GetObjectArrayElement(
                    moduleSources, index));
            if (!name || !moduleSource)
            {
                if (name) environment->DeleteLocalRef(name);
                if (moduleSource) environment->DeleteLocalRef(moduleSource);
                continue;
            }
            const char* nameChars = environment->GetStringUTFChars(name, nullptr);
            const char* sourceChars = environment->GetStringUTFChars(moduleSource, nullptr);
            if (nameChars && sourceChars)
                modules.emplace_back(nameChars, sourceChars);
            if (nameChars) environment->ReleaseStringUTFChars(name, nameChars);
            if (sourceChars) environment->ReleaseStringUTFChars(moduleSource, sourceChars);
            environment->DeleteLocalRef(name);
            environment->DeleteLocalRef(moduleSource);
        }
    }
    const playground::RunResult result = playground::runSource(
            sourceChars, environment->GetStringUTFLength(source), breakpoints, modules);
    environment->ReleaseStringUTFChars(source, sourceChars);

    std::string json = "{\"output\":\"";
    for (char value : result.output)
    {
        if (value == '"' || value == '\\')
            json += '\\';
        if (value == '\n')
            json += "\\n";
        else if (value == '\r')
            json += "\\r";
        else if (value == '\t')
            json += "\\t";
        else if (static_cast<unsigned char>(value) >= 0x20)
            json += value;
    }
    json += "\",\"breakpointLine\":" + std::to_string(result.breakpointLine)
            + ",\"parts\":[";
    for (size_t index = 0; index < result.parts.size(); ++index)
    {
        if (index != 0)
            json += ',';
        const playground::ScenePart& part = result.parts[index];
        json += "{\"position\":[" + jsonNumber(part.position[0]) + ','
                + jsonNumber(part.position[1]) + ',' + jsonNumber(part.position[2])
                + "],\"size\":[" + jsonNumber(part.size[0]) + ','
                + jsonNumber(part.size[1]) + ',' + jsonNumber(part.size[2])
                + "],\"color\":[" + jsonNumber(part.color[0]) + ','
                + jsonNumber(part.color[1]) + ',' + jsonNumber(part.color[2])
                + "],\"rotation\":[" + jsonNumber(part.rotation[0]) + ','
                + jsonNumber(part.rotation[1]) + ',' + jsonNumber(part.rotation[2])
                + "],\"shape\":" + std::to_string(part.shape) + "}";
    }
    json += "]}";
    return environment->NewStringUTF(json.c_str());
}
