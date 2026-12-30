#pragma once

#include <string>
#include <utility>
#include <vector>

namespace playground
{
struct ScenePart
{
    float position[3];
    float size[3];
    float color[3];
    float rotation[3];
    int shape;
};

struct RunResult
{
    std::string output;
    std::vector<ScenePart> parts;
    int breakpointLine = 0;
};

RunResult runSource(const char* source, size_t sourceLength,
        const std::vector<int>& breakpoints = {},
        const std::vector<std::pair<std::string, std::string>>& modules = {});
}
