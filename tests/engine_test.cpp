#include "luau_engine.h"

#include <cmath>
#include <cstdlib>
#include <iostream>
#include <string>

namespace
{
void require(bool condition, const char* message)
{
    if (!condition)
    {
        std::cerr << "FAIL: " << message << '\n';
        std::exit(1);
    }
}

bool near(float actual, float expected)
{
    return std::fabs(actual - expected) < 0.01f;
}

void testSceneAndApi()
{
    const char* source =
            "local base = Vector3.new(1, 2, 3)\n"
            "local position = base + Vector3.xAxis * 2\n"
            "assert(math.abs(base.Magnitude - math.sqrt(14)) < 0.001)\n"
            "local part = Instance.new('Part')\n"
            "part.Position = position\n"
            "part.Size = Vector3.new(2, 3, 4)\n"
            "part.Color = Color3.fromRGB(255, 128, 0)\n"
            "part.Shape = 'Ball'\n"
            "part.Parent = workspace\n"
            "assert(part:IsA('BasePart'))\n"
            "assert(#workspace:GetChildren() == 1)\n"
            "print('scene-ok')\n";
    playground::RunResult result = playground::runSource(source, std::string(source).size());
    require(result.output.find("scene-ok") != std::string::npos,
            "simulator API script should run");
    require(result.parts.size() == 1, "one workspace part should be in the scene");
    require(near(result.parts[0].position[0], 3)
            && near(result.parts[0].position[1], 2)
            && near(result.parts[0].position[2], 3), "part position should reach the viewer");
    require(near(result.parts[0].size[0], 2)
            && near(result.parts[0].size[1], 3)
            && near(result.parts[0].size[2], 4), "part size should reach the viewer");
    require(near(result.parts[0].color[0], 1)
            && near(result.parts[0].color[1], 128.0f / 255.0f)
            && near(result.parts[0].color[2], 0), "Color3 RGB values should reach the viewer");
    require(result.parts[0].shape == 1, "Ball parts should select the sphere geometry");
}

void testParentingAndDestroy()
{
    const char* source =
            "local folder = Instance.new('Folder')\n"
            "folder.Parent = workspace\n"
            "local part = Instance.new('Part', folder)\n"
            "assert(#folder:GetChildren() == 1)\n"
            "assert(#workspace:GetDescendants() == 2)\n"
            "part:Destroy()\n"
            "assert(#folder:GetChildren() == 0)\n";
    playground::RunResult result = playground::runSource(source, std::string(source).size());
    require(result.output.empty(), "parent and destroy API should complete without errors");
    require(result.parts.empty(), "nested or destroyed parts should not be rendered");

    const char* nested =
            "local folder = Instance.new('Folder', workspace)\n"
            "local part = Instance.new('Part', folder)\n"
            "part.Position = Vector3.new(1, 2, 3)\n";
    result = playground::runSource(nested, std::string(nested).size());
    require(result.parts.size() == 1, "parts nested under workspace should be rendered");
    require(near(result.parts[0].position[0], 1)
            && near(result.parts[0].position[1], 2)
            && near(result.parts[0].position[2], 3), "nested part transforms should be preserved");

    const char* rotated =
            "local model = Instance.new('Model', workspace)\n"
            "model.Pivot = CFrame.new(10, 0, 0) * CFrame.Angles(0, math.pi / 2, 0)\n"
            "local part = Instance.new('Part', model)\n"
            "part.Position = Vector3.new(2, 0, 0)\n";
    result = playground::runSource(rotated, std::string(rotated).size());
    require(result.parts.size() == 1, "parts in transformed models should be rendered");
    require(near(result.parts[0].position[0], 10)
            && near(result.parts[0].position[2], -2),
            "parent rotation should transform child world position");
    require(near(result.parts[0].rotation[1], 1.5708f),
            "parent rotation should be passed to the viewer");
    const char* wedge =
            "local part = Instance.new('WedgePart', workspace)\n";
    result = playground::runSource(wedge, std::string(wedge).size());
    require(result.parts.size() == 1 && result.parts[0].shape == 2,
            "WedgePart should select wedge geometry");

    const char* cframePart =
            "local part = Instance.new('Part')\n"
            "part.CFrame = CFrame.new(3, 4, 5) * CFrame.Angles(0, math.pi / 2, 0)\n"
            "part.Parent = workspace\n";
    result = playground::runSource(cframePart, std::string(cframePart).size());
    require(result.parts.size() == 1
            && near(result.parts[0].position[0], 3)
            && near(result.parts[0].position[1], 4)
            && near(result.parts[0].position[2], 5)
            && near(result.parts[0].rotation[1], 1.5708f),
            "CFrame transform should be reflected in part scene data");
}

void testLocalModulesTweenAndRunService()
{
    const char* source =
            "local helper = require('Helper')\n"
            "assert(helper.value == 7)\n"
            "assert(rawequal(helper, require('Helper')))\n"
            "local part = Instance.new('Part', workspace)\n"
            "local tween = TweenService:Create(part, TweenInfo.new(1), {\n"
            "    Position = Vector3.new(4, 2, 1)\n"
            "})\n"
            "tween:Play()\n"
            "assert(part.Position.X == 4)\n"
            "assert(RunService:IsRunning() and RunService:IsServer())\n"
            "RunService.Heartbeat:Connect(function(deltaTime)\n"
            "    assert(deltaTime > 0)\n"
            "    print('heartbeat-ok')\n"
            "end)\n";
    const std::vector<std::pair<std::string, std::string>> modules = {
            {"Helper", "return { value = 7 }"}
    };
    playground::RunResult result = playground::runSource(source,
            std::string(source).size(), {}, modules);
    require(result.output.find("heartbeat-ok") != std::string::npos,
            "RunService Heartbeat should dispatch connected callbacks");
    require(result.parts.size() == 1
            && near(result.parts[0].position[0], 4)
            && near(result.parts[0].position[1], 2)
            && near(result.parts[0].position[2], 1),
            "TweenService should apply local target properties to the preview scene");
}

void testErrorsAndLimits()
{
    const char* broken = "error('expected-test-error')";
    playground::RunResult error = playground::runSource(broken, std::string(broken).size());
    require(error.output.find("expected-test-error") != std::string::npos,
            "runtime errors should be returned to the editor");
    const char* lineError = "local value = 1\nerror('line-two-error')";
    error = playground::runSource(lineError, std::string(lineError).size());
    require(error.output.find("playground:2:") != std::string::npos,
            "runtime errors should retain source line numbers");

    const char* infinite = "while true do end";
    playground::RunResult timeout =
            playground::runSource(infinite, std::string(infinite).size());
    require(timeout.output.find("execution time limit exceeded") != std::string::npos,
            "infinite scripts should time out");

    std::string oversized(256 * 1024 + 1, ' ');
    playground::RunResult tooLarge = playground::runSource(oversized.data(), oversized.size());
    require(tooLarge.output.find("256 KiB limit") != std::string::npos,
            "oversized scripts should be rejected");

    const char* breakpointScript =
            "local part = Instance.new('Part')\n"
            "part.Position = Vector3.new(2, 0, 0)\n"
            "part.Parent = workspace\n"
            "print('after breakpoint')\n";
    playground::RunResult paused =
            playground::runSource(breakpointScript, std::string(breakpointScript).size(), {4});
    require(paused.breakpointLine == 4, "configured breakpoint should stop at its line");
    require(paused.output.find("after breakpoint") == std::string::npos,
            "script should pause before executing the breakpoint line");
    require(paused.parts.size() == 1, "scene state should be inspectable while paused");
}
}

int main()
{
    testSceneAndApi();
    testParentingAndDestroy();
    testLocalModulesTweenAndRunService();
    testErrorsAndLimits();
    std::cout << "All Luau playground engine tests passed.\n";
    return 0;
}
