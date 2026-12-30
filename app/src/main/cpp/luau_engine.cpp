#include "luau_engine.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <map>
#include <set>
#include <sstream>
#include <utility>

#include "lua.h"
#include "luacode.h"
#include "lualib.h"

namespace playground
{
namespace
{
constexpr size_t kMaxSourceBytes = 256 * 1024;
constexpr size_t kMaxOutputBytes = 32 * 1024;
constexpr size_t kMaxVmBytes = 32 * 1024 * 1024;
constexpr int kMaxRunSeconds = 2;

struct RunContext
{
    std::string output;
    std::vector<int> instances;
    std::vector<int> breakpoints;
    std::vector<std::pair<std::string, std::string>> modules;
    std::map<std::string, int> moduleReferences;
    std::set<std::string> loadedModules;
    std::set<std::string> loadingModules;
    std::vector<int> heartbeatCallbacks;
    int workspaceRef = LUA_NOREF;
    int breakpointLine = 0;
    std::chrono::steady_clock::time_point deadline;
};

struct MemoryBudget
{
    size_t used = 0;
};

void* limitedAllocator(void* userData, void* pointer, size_t oldSize, size_t newSize)
{
    auto* budget = static_cast<MemoryBudget*>(userData);
    if (newSize == 0)
    {
        if (pointer)
        {
            budget->used = budget->used >= oldSize ? budget->used - oldSize : 0;
            std::free(pointer);
        }
        return nullptr;
    }

    const size_t previousSize = pointer ? oldSize : 0;
    if (newSize > previousSize && budget->used + (newSize - previousSize) > kMaxVmBytes)
        return nullptr;

    void* resized = std::realloc(pointer, newSize);
    if (resized)
        budget->used = budget->used - previousSize + newSize;
    return resized;
}

void appendOutput(RunContext& context, const char* text, size_t length)
{
    if (context.output.size() >= kMaxOutputBytes)
        return;

    const size_t available = kMaxOutputBytes - context.output.size();
    const size_t appendLength = std::min(length, available);
    context.output.append(text, appendLength);
    if (appendLength < length && context.output.size() + 20 <= kMaxOutputBytes)
        context.output.append("\n[output truncated]");
}

int connectHeartbeat(lua_State* state)
{
    auto* context = static_cast<RunContext*>(lua_touserdata(state, lua_upvalueindex(1)));
    luaL_checktype(state, 2, LUA_TFUNCTION);
    lua_pushvalue(state, 2);
    context->heartbeatCallbacks.push_back(lua_ref(state, -1));
    lua_newtable(state);
    lua_pushboolean(state, 1);
    lua_setfield(state, -2, "Connected");
    return 1;
}

int waitHeartbeat(lua_State* state)
{
    lua_pushnumber(state, 1.0 / 60.0);
    return 1;
}

int runServiceIsRunning(lua_State* state)
{
    lua_pushboolean(state, 1);
    return 1;
}

int runServiceIsServer(lua_State* state)
{
    lua_pushboolean(state, 1);
    return 1;
}

int runServiceIsClient(lua_State* state)
{
    lua_pushboolean(state, 0);
    return 1;
}

int runServiceIsStudio(lua_State* state)
{
    lua_pushboolean(state, 1);
    return 1;
}

int playTween(lua_State* state)
{
    lua_pushnil(state);
    while (lua_next(state, lua_upvalueindex(2)) != 0)
    {
        if (lua_type(state, -2) == LUA_TSTRING)
        {
            const char* property = lua_tostring(state, -2);
            lua_pushvalue(state, -1);
            lua_setfield(state, lua_upvalueindex(1), property);
        }
        lua_pop(state, 1);
    }
    return 0;
}

int createTween(lua_State* state)
{
    luaL_checktype(state, 2, LUA_TTABLE);
    luaL_checktype(state, 4, LUA_TTABLE);
    lua_newtable(state);
    lua_pushvalue(state, 2);
    lua_pushvalue(state, 4);
    lua_pushcclosure(state, playTween, "Tween.Play", 2);
    lua_setfield(state, -2, "Play");
    return 1;
}

int tweenInfoNew(lua_State* state)
{
    lua_newtable(state);
    lua_pushnumber(state, luaL_optnumber(state, 1, 1));
    lua_setfield(state, -2, "Time");
    return 1;
}

void fireHeartbeat(RunContext& context, lua_State* state)
{
    for (int reference : context.heartbeatCallbacks)
    {
        const int base = lua_gettop(state);
        lua_getref(state, reference);
        lua_pushnumber(state, 1.0 / 60.0);
        if (lua_pcall(state, 1, 0, 0) != 0)
        {
            const char* error = lua_tostring(state, -1);
            appendOutput(context, "Heartbeat: ", 11);
            appendOutput(context, error ? error : "callback failed",
                    error ? std::strlen(error) : 14);
            appendOutput(context, "\n", 1);
        }
        lua_settop(state, base);
    }
}

int requireModule(lua_State* state)
{
    auto* context = static_cast<RunContext*>(lua_touserdata(state, lua_upvalueindex(1)));
    const char* requested = luaL_checkstring(state, 1);
    const std::string name(requested);
    auto cached = context->moduleReferences.find(name);
    if (context->loadedModules.count(name) != 0 && cached != context->moduleReferences.end())
    {
        lua_getref(state, cached->second);
        return 1;
    }

    auto module = std::find_if(context->modules.begin(), context->modules.end(),
            [&name](const auto& entry) { return entry.first == name; });
    if (module == context->modules.end())
    {
        luaL_error(state, "module '%s' was not found in this project", requested);
        return 0;
    }
    if (context->loadingModules.count(name) != 0)
    {
        luaL_error(state, "cyclic local module dependency: %s", requested);
        return 0;
    }

    context->loadingModules.insert(name);
    size_t bytecodeLength = 0;
    lua_CompileOptions options{};
    options.optimizationLevel = 0;
    options.debugLevel = 2;
    char* bytecode = luau_compile(module->second.data(), module->second.size(),
            &options, &bytecodeLength);
    if (!bytecode)
    {
        context->loadingModules.erase(name);
        luaL_error(state, "could not compile local module '%s'", requested);
        return 0;
    }
    const std::string chunkName = "=" + name;
    int status = luau_load(state, chunkName.c_str(), bytecode, bytecodeLength, 0);
    std::free(bytecode);
    if (status == 0)
    {
        status = lua_pcall(state, 0, 1, 0);
    }
    context->loadingModules.erase(name);
    if (status != 0)
    {
        lua_error(state);
        return 0;
    }
    lua_pushvalue(state, -1);
    context->moduleReferences[name] = lua_ref(state, -1);
    context->loadedModules.insert(name);
    return 1;
}

int printFunction(lua_State* state)
{
    auto* context = static_cast<RunContext*>(lua_touserdata(state, lua_upvalueindex(1)));
    for (int index = 1; index <= lua_gettop(state); ++index)
    {
        if (index > 1)
            appendOutput(*context, "\t", 1);
        size_t length = 0;
        const char* value = luaL_tolstring(state, index, &length);
        if (value)
            appendOutput(*context, value, length);
        lua_pop(state, 1);
    }
    appendOutput(*context, "\n", 1);
    return 0;
}

double vectorComponent(lua_State* state, int index, const char* field)
{
    lua_getfield(state, index, field);
    const double value = luaL_optnumber(state, -1, 0);
    lua_pop(state, 1);
    return value;
}

void pushVector(lua_State* state, double x, double y, double z)
{
    lua_newtable(state);
    lua_pushnumber(state, x);
    lua_setfield(state, -2, "X");
    lua_pushnumber(state, y);
    lua_setfield(state, -2, "Y");
    lua_pushnumber(state, z);
    lua_setfield(state, -2, "Z");
    luaL_getmetatable(state, "Playground.Vector3");
    lua_setmetatable(state, -2);
}

int vectorIndex(lua_State* state)
{
    const char* key = luaL_checkstring(state, 2);
    const double x = vectorComponent(state, 1, "X");
    const double y = vectorComponent(state, 1, "Y");
    const double z = vectorComponent(state, 1, "Z");
    if (std::strcmp(key, "Magnitude") == 0)
        lua_pushnumber(state, std::sqrt(x * x + y * y + z * z));
    else if (std::strcmp(key, "Unit") == 0)
    {
        const double magnitude = std::sqrt(x * x + y * y + z * z);
        const double divisor = magnitude == 0 ? 1 : magnitude;
        pushVector(state, x / divisor, y / divisor, z / divisor);
    }
    else
        lua_pushnil(state);
    return 1;
}

int vectorAdd(lua_State* state)
{
    pushVector(state,
            vectorComponent(state, 1, "X") + vectorComponent(state, 2, "X"),
            vectorComponent(state, 1, "Y") + vectorComponent(state, 2, "Y"),
            vectorComponent(state, 1, "Z") + vectorComponent(state, 2, "Z"));
    return 1;
}

int vectorSubtract(lua_State* state)
{
    pushVector(state,
            vectorComponent(state, 1, "X") - vectorComponent(state, 2, "X"),
            vectorComponent(state, 1, "Y") - vectorComponent(state, 2, "Y"),
            vectorComponent(state, 1, "Z") - vectorComponent(state, 2, "Z"));
    return 1;
}

int vectorMultiply(lua_State* state)
{
    double scalar;
    if (lua_istable(state, 1))
        scalar = luaL_checknumber(state, 2);
    else
        scalar = luaL_checknumber(state, 1);
    const int vectorIndex = lua_istable(state, 1) ? 1 : 2;
    pushVector(state,
            vectorComponent(state, vectorIndex, "X") * scalar,
            vectorComponent(state, vectorIndex, "Y") * scalar,
            vectorComponent(state, vectorIndex, "Z") * scalar);
    return 1;
}

int vectorDivide(lua_State* state)
{
    const double scalar = luaL_checknumber(state, 2);
    if (scalar == 0)
    {
        luaL_error(state, "attempt to divide Vector3 by zero");
        return 0;
    }
    pushVector(state,
            vectorComponent(state, 1, "X") / scalar,
            vectorComponent(state, 1, "Y") / scalar,
            vectorComponent(state, 1, "Z") / scalar);
    return 1;
}

int vectorNegate(lua_State* state)
{
    pushVector(state, -vectorComponent(state, 1, "X"),
            -vectorComponent(state, 1, "Y"), -vectorComponent(state, 1, "Z"));
    return 1;
}

int vectorToString(lua_State* state)
{
    std::ostringstream value;
    value << "Vector3(" << vectorComponent(state, 1, "X") << ", "
          << vectorComponent(state, 1, "Y") << ", "
          << vectorComponent(state, 1, "Z") << ')';
    lua_pushstring(state, value.str().c_str());
    return 1;
}

void rotateVector(const double rotation[3], const double input[3], double output[3])
{
    const double cx = std::cos(rotation[0]), sx = std::sin(rotation[0]);
    const double cy = std::cos(rotation[1]), sy = std::sin(rotation[1]);
    const double cz = std::cos(rotation[2]), sz = std::sin(rotation[2]);
    const double x1 = input[0];
    const double y1 = cx * input[1] - sx * input[2];
    const double z1 = sx * input[1] + cx * input[2];
    const double x2 = cy * x1 + sy * z1;
    const double y2 = y1;
    const double z2 = -sy * x1 + cy * z1;
    output[0] = cz * x2 - sz * y2;
    output[1] = sz * x2 + cz * y2;
    output[2] = z2;
}

void rotationMatrix(const double rotation[3], double matrix[9])
{
    const double cx = std::cos(rotation[0]), sx = std::sin(rotation[0]);
    const double cy = std::cos(rotation[1]), sy = std::sin(rotation[1]);
    const double cz = std::cos(rotation[2]), sz = std::sin(rotation[2]);
    matrix[0] = cz * cy;
    matrix[1] = cz * sy * sx - sz * cx;
    matrix[2] = cz * sy * cx + sz * sx;
    matrix[3] = sz * cy;
    matrix[4] = sz * sy * sx + cz * cx;
    matrix[5] = sz * sy * cx - cz * sx;
    matrix[6] = -sy;
    matrix[7] = cy * sx;
    matrix[8] = cy * cx;
}

void composeRotation(const double parent[3], const double local[3], double result[3])
{
    double a[9], b[9], c[9];
    rotationMatrix(parent, a);
    rotationMatrix(local, b);
    for (int row = 0; row < 3; ++row)
        for (int column = 0; column < 3; ++column)
            c[row * 3 + column] = a[row * 3] * b[column]
                    + a[row * 3 + 1] * b[3 + column]
                    + a[row * 3 + 2] * b[6 + column];
    result[1] = std::asin(std::clamp(-c[6], -1.0, 1.0));
    if (std::fabs(std::cos(result[1])) > 1e-8)
    {
        result[0] = std::atan2(c[7], c[8]);
        result[2] = std::atan2(c[3], c[0]);
    }
    else
    {
        result[0] = std::atan2(-c[5], c[4]);
        result[2] = 0;
    }
}

void pushCFrame(lua_State* state, double x, double y, double z,
        double rx, double ry, double rz)
{
    lua_newtable(state);
    pushVector(state, x, y, z);
    lua_setfield(state, -2, "Position");
    lua_pushnumber(state, x);
    lua_setfield(state, -2, "X");
    lua_pushnumber(state, y);
    lua_setfield(state, -2, "Y");
    lua_pushnumber(state, z);
    lua_setfield(state, -2, "Z");
    pushVector(state, rx, ry, rz);
    lua_setfield(state, -2, "_Rotation");
    luaL_getmetatable(state, "Playground.CFrame");
    lua_setmetatable(state, -2);
}

int cframeMultiply(lua_State* state)
{
    const double ap[3] = {vectorComponent(state, 1, "X"),
            vectorComponent(state, 1, "Y"), vectorComponent(state, 1, "Z")};
    const double bp[3] = {vectorComponent(state, 2, "X"),
            vectorComponent(state, 2, "Y"), vectorComponent(state, 2, "Z")};
    double rotationA[3] = {}, rotationB[3] = {};
    lua_getfield(state, 1, "_Rotation");
    if (lua_istable(state, -1))
    {
        rotationA[0] = vectorComponent(state, -1, "X");
        rotationA[1] = vectorComponent(state, -1, "Y");
        rotationA[2] = vectorComponent(state, -1, "Z");
    }
    lua_pop(state, 1);
    lua_getfield(state, 2, "_Rotation");
    if (lua_istable(state, -1))
    {
        rotationB[0] = vectorComponent(state, -1, "X");
        rotationB[1] = vectorComponent(state, -1, "Y");
        rotationB[2] = vectorComponent(state, -1, "Z");
    }
    lua_pop(state, 1);
    double rotated[3];
    rotateVector(rotationA, bp, rotated);
    double combinedRotation[3];
    composeRotation(rotationA, rotationB, combinedRotation);
    pushCFrame(state, ap[0] + rotated[0], ap[1] + rotated[1], ap[2] + rotated[2],
            combinedRotation[0], combinedRotation[1], combinedRotation[2]);
    return 1;
}

void pushClosure(lua_State* state, const char* name, lua_CFunction function, void* context)
{
    lua_pushlightuserdata(state, context);
    lua_pushcclosure(state, function, name, 1);
}

void setClosure(lua_State* state, const char* name, lua_CFunction function, void* context)
{
    pushClosure(state, name, function, context);
    lua_setglobal(state, name);
}

void setTableClosure(lua_State* state, const char* name, lua_CFunction function, void* context)
{
    pushClosure(state, name, function, context);
    lua_setfield(state, -2, name);
}

int vectorNew(lua_State* state)
{
    pushVector(state, luaL_optnumber(state, 1, 0),
            luaL_optnumber(state, 2, 0), luaL_optnumber(state, 3, 0));
    return 1;
}

int colorNew(lua_State* state)
{
    lua_newtable(state);
    for (int index = 0; index < 3; ++index)
    {
        const double component = std::clamp(luaL_optnumber(state, index + 1, 0), 0.0, 1.0);
        lua_pushnumber(state, component);
        lua_setfield(state, -2, index == 0 ? "R" : index == 1 ? "G" : "B");
    }
    return 1;
}

int colorFromRgb(lua_State* state)
{
    lua_newtable(state);
    for (int index = 0; index < 3; ++index)
    {
        const double component = std::clamp(luaL_optnumber(state, index + 1, 0), 0.0, 255.0) / 255.0;
        lua_pushnumber(state, component);
        lua_setfield(state, -2, index == 0 ? "R" : index == 1 ? "G" : "B");
    }
    return 1;
}

int cframeNew(lua_State* state)
{
    double x = 0;
    double y = 0;
    double z = 0;
    if (lua_istable(state, 1))
    {
        x = vectorComponent(state, 1, "X");
        y = vectorComponent(state, 1, "Y");
        z = vectorComponent(state, 1, "Z");
    }
    else
    {
        x = luaL_optnumber(state, 1, 0);
        y = luaL_optnumber(state, 2, 0);
        z = luaL_optnumber(state, 3, 0);
    }
    const double rx = luaL_optnumber(state, 4, 0);
    const double ry = luaL_optnumber(state, 5, 0);
    const double rz = luaL_optnumber(state, 6, 0);
    pushCFrame(state, x, y, z, rx, ry, rz);
    return 1;
}

int cframeAngles(lua_State* state)
{
    pushCFrame(state, 0, 0, 0, luaL_optnumber(state, 1, 0),
            luaL_optnumber(state, 2, 0), luaL_optnumber(state, 3, 0));
    return 1;
}

void pushInstanceList(lua_State* state, RunContext* context, int parentIndex)
{
    parentIndex = lua_absindex(state, parentIndex);
    lua_newtable(state);
    int resultIndex = 1;
    for (int reference : context->instances)
    {
        lua_getref(state, reference);
        lua_getfield(state, -1, "Parent");
        const bool isChild = lua_rawequal(state, -1, parentIndex) != 0;
        lua_pop(state, 1);
        if (isChild)
        {
            lua_pushvalue(state, -1);
            lua_rawseti(state, -3, resultIndex++);
        }
        lua_pop(state, 1);
    }
}

int getChildren(lua_State* state)
{
    auto* context = static_cast<RunContext*>(lua_touserdata(state, lua_upvalueindex(1)));
    pushInstanceList(state, context, 1);
    return 1;
}

bool hasAncestor(lua_State* state, int instanceIndex, int ancestorIndex, size_t limit)
{
    instanceIndex = lua_absindex(state, instanceIndex);
    ancestorIndex = lua_absindex(state, ancestorIndex);
    lua_getfield(state, instanceIndex, "Parent");
    for (size_t depth = 0; depth <= limit; ++depth)
    {
        if (lua_rawequal(state, -1, ancestorIndex))
        {
            lua_pop(state, 1);
            return true;
        }
        if (!lua_istable(state, -1))
        {
            lua_pop(state, 1);
            return false;
        }
        lua_getfield(state, -1, "Parent");
        lua_remove(state, -2);
    }
    lua_pop(state, 1);
    return false;
}

int instanceIsA(lua_State* state)
{
    const char* requested = luaL_checkstring(state, 2);
    lua_getfield(state, 1, "ClassName");
    const char* actual = lua_tostring(state, -1);
    const bool matches = actual && (std::strcmp(actual, requested) == 0
            || (std::strcmp(requested, "BasePart") == 0
                && (std::strcmp(actual, "Part") == 0
                    || std::strcmp(actual, "MeshPart") == 0))
            || (std::strcmp(requested, "Instance") == 0));
    lua_pop(state, 1);
    lua_pushboolean(state, matches);
    return 1;
}

int instanceDestroy(lua_State* state)
{
    lua_pushnil(state);
    lua_setfield(state, 1, "Parent");
    lua_pushboolean(state, 1);
    lua_setfield(state, 1, "Destroyed");
    return 0;
}

int getDescendants(lua_State* state)
{
    auto* context = static_cast<RunContext*>(lua_touserdata(state, lua_upvalueindex(1)));
    lua_newtable(state);
    const int resultIndex = lua_absindex(state, -1);
    int resultCount = 0;
    for (int reference : context->instances)
    {
        lua_getref(state, reference);
        if (hasAncestor(state, -1, 1, context->instances.size()))
        {
            lua_pushvalue(state, -1);
            lua_rawseti(state, resultIndex, ++resultCount);
        }
        lua_pop(state, 1);
    }
    return 1;
}

int instanceNew(lua_State* state)
{
    auto* context = static_cast<RunContext*>(lua_touserdata(state, lua_upvalueindex(1)));
    const char* className = luaL_checkstring(state, 1);
    lua_newtable(state);
    lua_pushstring(state, className);
    lua_setfield(state, -2, "ClassName");
    lua_pushstring(state, className);
    lua_setfield(state, -2, "Name");
    lua_pushboolean(state, 0);
    lua_setfield(state, -2, "Destroyed");
    setTableClosure(state, "GetChildren", getChildren, context);
    setTableClosure(state, "GetDescendants", getDescendants, context);
    setTableClosure(state, "IsA", instanceIsA, nullptr);
    setTableClosure(state, "Destroy", instanceDestroy, nullptr);

    const bool isPart = std::strcmp(className, "Part") == 0
            || std::strcmp(className, "MeshPart") == 0
            || std::strcmp(className, "WedgePart") == 0;
    if (isPart)
    {
        pushVector(state, 0, 0, 0);
        lua_setfield(state, -2, "Position");
        pushVector(state, 4, 1, 2);
        lua_setfield(state, -2, "Size");
        pushVector(state, 0, 0, 0);
        lua_setfield(state, -2, "Orientation");
        lua_pushstring(state, "Block");
        lua_setfield(state, -2, "Shape");
        lua_newtable(state);
        lua_pushnumber(state, 0.64);
        lua_setfield(state, -2, "R");
        lua_pushnumber(state, 0.66);
        lua_setfield(state, -2, "G");
        lua_pushnumber(state, 0.68);
        lua_setfield(state, -2, "B");
        lua_setfield(state, -2, "Color");
    }

    lua_pushvalue(state, -1);
    context->instances.push_back(lua_ref(state, -1));
    if (!lua_isnoneornil(state, 2))
    {
        lua_pushvalue(state, 2);
        lua_setfield(state, -2, "Parent");
    }
    return 1;
}

void removeGlobal(lua_State* state, const char* name)
{
    lua_pushnil(state);
    lua_setglobal(state, name);
}

double getTableNumber(lua_State* state, int tableIndex, const char* key, double fallback)
{
    lua_getfield(state, tableIndex, key);
    const double value = lua_isnumber(state, -1) ? lua_tonumber(state, -1) : fallback;
    lua_pop(state, 1);
    return value;
}

void readVector(lua_State* state, int tableIndex, const char* key, float* result,
        float defaultX, float defaultY, float defaultZ)
{
    tableIndex = lua_absindex(state, tableIndex);
    lua_getfield(state, tableIndex, key);
    if (lua_istable(state, -1))
    {
        result[0] = static_cast<float>(vectorComponent(state, -1, "X"));
        result[1] = static_cast<float>(vectorComponent(state, -1, "Y"));
        result[2] = static_cast<float>(vectorComponent(state, -1, "Z"));
    }
    else
    {
        result[0] = defaultX;
        result[1] = defaultY;
        result[2] = defaultZ;
    }
    lua_pop(state, 1);
}

struct Transform
{
    double position[3] = {};
    double rotation[3] = {};
};

Transform compose(const Transform& parent, const Transform& local)
{
    Transform result;
    double rotated[3];
    rotateVector(parent.rotation, local.position, rotated);
    for (int index = 0; index < 3; ++index)
    {
        result.position[index] = parent.position[index] + rotated[index];
    }
    composeRotation(parent.rotation, local.rotation, result.rotation);
    return result;
}

Transform instanceTransform(lua_State* state, int instanceIndex)
{
    const int originalTop = lua_gettop(state);
    Transform transform;
    instanceIndex = lua_absindex(state, instanceIndex);
    lua_getfield(state, instanceIndex, "CFrame");
    if (lua_istable(state, -1))
    {
        transform.position[0] = vectorComponent(state, -1, "X");
        transform.position[1] = vectorComponent(state, -1, "Y");
        transform.position[2] = vectorComponent(state, -1, "Z");
        lua_getfield(state, -1, "_Rotation");
        if (lua_istable(state, -1))
        {
            for (int axis = 0; axis < 3; ++axis)
                transform.rotation[axis] = vectorComponent(state, -1,
                        axis == 0 ? "X" : axis == 1 ? "Y" : "Z");
        }
        lua_pop(state, 1);
    }
    else
    {
        lua_pop(state, 1);
        const char* className = nullptr;
        lua_getfield(state, instanceIndex, "ClassName");
        className = lua_tostring(state, -1);
        const bool isPart = className && (std::strcmp(className, "Part") == 0
                || std::strcmp(className, "MeshPart") == 0
                || std::strcmp(className, "WedgePart") == 0);
        lua_pop(state, 1);
        if (isPart)
        {
            float position[3];
            float orientation[3];
            readVector(state, instanceIndex, "Position", position, 0, 0, 0);
            readVector(state, instanceIndex, "Orientation", orientation, 0, 0, 0);
            for (int axis = 0; axis < 3; ++axis)
            {
                transform.position[axis] = position[axis];
                transform.rotation[axis] = orientation[axis] * 0.017453292519943295;
            }
        }
        else
        {
            lua_getfield(state, instanceIndex, "Pivot");
            if (lua_istable(state, -1))
            {
                transform.position[0] = vectorComponent(state, -1, "X");
                transform.position[1] = vectorComponent(state, -1, "Y");
                transform.position[2] = vectorComponent(state, -1, "Z");
                lua_getfield(state, -1, "_Rotation");
                if (lua_istable(state, -1))
                {
                    for (int axis = 0; axis < 3; ++axis)
                        transform.rotation[axis] = vectorComponent(state, -1,
                                axis == 0 ? "X" : axis == 1 ? "Y" : "Z");
                }
                lua_pop(state, 1);
            }
            lua_pop(state, 1);
        }
    }
    lua_settop(state, originalTop);
    return transform;
}

Transform worldTransform(lua_State* state, RunContext& context, int instanceIndex)
{
    std::vector<int> chain;
    instanceIndex = lua_absindex(state, instanceIndex);
    const int originalTop = lua_gettop(state);
    lua_pushvalue(state, instanceIndex);
    int current = lua_absindex(state, -1);
    for (size_t depth = 0; depth <= context.instances.size(); ++depth)
    {
        bool cycle = false;
        for (int reference : chain)
        {
            lua_getref(state, reference);
            cycle = lua_rawequal(state, current, -1) != 0;
            lua_pop(state, 1);
            if (cycle)
                break;
        }
        if (cycle)
        {
            lua_pop(state, 1);
            break;
        }
        chain.push_back(lua_ref(state, current));
        lua_getfield(state, current, "Parent");
        lua_remove(state, current);
        if (!lua_istable(state, -1))
        {
            lua_pop(state, 1);
            break;
        }
        current = lua_absindex(state, -1);
    }
    lua_settop(state, originalTop);

    Transform transform;
    for (auto it = chain.rbegin(); it != chain.rend(); ++it)
    {
        lua_getref(state, *it);
        transform = compose(transform, instanceTransform(state, -1));
        lua_pop(state, 1);
        lua_unref(state, *it);
    }
    return transform;
}

std::vector<ScenePart> collectScene(lua_State* state, RunContext& context)
{
    std::vector<ScenePart> parts;
    lua_getref(state, context.workspaceRef);
    const int workspaceIndex = lua_absindex(state, -1);

    for (int reference : context.instances)
    {
        lua_getref(state, reference);
        const int instanceIndex = lua_absindex(state, -1);
        const bool inWorkspace =
                hasAncestor(state, instanceIndex, workspaceIndex, context.instances.size());
        lua_getfield(state, instanceIndex, "ClassName");
        const char* className = lua_tostring(state, -1);
        const bool isPart = className && (std::strcmp(className, "Part") == 0
                || std::strcmp(className, "MeshPart") == 0
                || std::strcmp(className, "WedgePart") == 0);
        lua_pop(state, 1);
        lua_getfield(state, instanceIndex, "Destroyed");
        const bool destroyed = lua_toboolean(state, -1) != 0;
        lua_pop(state, 1);

        if (inWorkspace && isPart && !destroyed && parts.size() < 128)
        {
            ScenePart part{};
            const Transform transform = worldTransform(state, context, instanceIndex);
            for (int axis = 0; axis < 3; ++axis)
            {
                part.position[axis] = static_cast<float>(transform.position[axis]);
                part.rotation[axis] = static_cast<float>(transform.rotation[axis]);
            }
            readVector(state, instanceIndex, "Size", part.size, 4, 1, 2);
            lua_getfield(state, instanceIndex, "Color");
            if (lua_istable(state, -1))
            {
                part.color[0] = static_cast<float>(getTableNumber(state, -1, "R", 0.64));
                part.color[1] = static_cast<float>(getTableNumber(state, -1, "G", 0.66));
                part.color[2] = static_cast<float>(getTableNumber(state, -1, "B", 0.68));
            }
            else
            {
                part.color[0] = 0.64f;
                part.color[1] = 0.66f;
                part.color[2] = 0.68f;
            }
            lua_pop(state, 1);
            lua_getfield(state, instanceIndex, "Shape");
            const char* shape = lua_tostring(state, -1);
            if (className && std::strcmp(className, "WedgePart") == 0)
                part.shape = 2;
            else if (shape && std::strcmp(shape, "Ball") == 0)
                part.shape = 1;
            else
                part.shape = 0;
            lua_pop(state, 1);
            parts.push_back(part);
        }
        lua_pop(state, 1);
    }
    lua_pop(state, 1);
    return parts;
}

void executionInterrupt(lua_State* state, int)
{
    auto* context = static_cast<RunContext*>(lua_callbacks(state)->userdata);
    if (std::chrono::steady_clock::now() >= context->deadline)
        luaL_error(state, "execution time limit exceeded (2 seconds)");
}

void breakpointCallback(lua_State* state, lua_Debug* debug)
{
    if (debug)
    {
        auto* context = static_cast<RunContext*>(lua_callbacks(state)->userdata);
        context->breakpointLine = debug->currentline;
        luaL_error(state, "debugger breakpoint");
    }
}
}

RunResult runSource(const char* source, size_t sourceLength,
        const std::vector<int>& breakpoints,
        const std::vector<std::pair<std::string, std::string>>& modules)
{
    RunResult result;
    if (sourceLength > kMaxSourceBytes)
    {
        result.output = "Error: source exceeds the 256 KiB limit.";
        return result;
    }

    MemoryBudget memoryBudget;
    RunContext context;
    context.breakpoints = breakpoints;
    context.modules = modules;
    context.deadline = std::chrono::steady_clock::now() + std::chrono::seconds(kMaxRunSeconds);
    lua_State* state = lua_newstate(limitedAllocator, &memoryBudget);
    if (!state)
    {
        result.output = "Error: could not create the Luau VM.";
        return result;
    }

    luaL_openlibs(state);
    pushClosure(state, "print", printFunction, &context);
    lua_setglobal(state, "print");
    pushClosure(state, "require", requireModule, &context);
    lua_setglobal(state, "require");

    lua_newtable(state);
    lua_pushvalue(state, -1);
    context.workspaceRef = lua_ref(state, -1);
    setTableClosure(state, "GetChildren", getChildren, &context);
    setTableClosure(state, "GetDescendants", getDescendants, &context);
    lua_setglobal(state, "workspace");

    lua_newtable(state);
    setTableClosure(state, "new", instanceNew, &context);
    lua_setglobal(state, "Instance");

    lua_newtable(state);
    setTableClosure(state, "IsRunning", runServiceIsRunning, nullptr);
    setTableClosure(state, "IsServer", runServiceIsServer, nullptr);
    setTableClosure(state, "IsClient", runServiceIsClient, nullptr);
    setTableClosure(state, "IsStudio", runServiceIsStudio, nullptr);
    lua_newtable(state);
    setTableClosure(state, "Connect", connectHeartbeat, &context);
    setTableClosure(state, "Wait", waitHeartbeat, nullptr);
    lua_pushvalue(state, -1);
    lua_setfield(state, -3, "Heartbeat");
    lua_pushvalue(state, -1);
    lua_setfield(state, -3, "Stepped");
    lua_setfield(state, -2, "RenderStepped");
    lua_setglobal(state, "RunService");

    lua_newtable(state);
    setTableClosure(state, "Create", createTween, nullptr);
    lua_setglobal(state, "TweenService");

    lua_newtable(state);
    setTableClosure(state, "new", tweenInfoNew, nullptr);
    lua_setglobal(state, "TweenInfo");

    luaL_newmetatable(state, "Playground.Vector3");
    setTableClosure(state, "__index", vectorIndex, nullptr);
    setTableClosure(state, "__add", vectorAdd, nullptr);
    setTableClosure(state, "__sub", vectorSubtract, nullptr);
    setTableClosure(state, "__mul", vectorMultiply, nullptr);
    setTableClosure(state, "__div", vectorDivide, nullptr);
    setTableClosure(state, "__unm", vectorNegate, nullptr);
    setTableClosure(state, "__tostring", vectorToString, nullptr);
    lua_pop(state, 1);

    luaL_newmetatable(state, "Playground.CFrame");
    setTableClosure(state, "__mul", cframeMultiply, nullptr);
    lua_pop(state, 1);

    lua_newtable(state);
    setTableClosure(state, "new", vectorNew, nullptr);
    pushVector(state, 0, 0, 0);
    lua_setfield(state, -2, "zero");
    pushVector(state, 1, 1, 1);
    lua_setfield(state, -2, "one");
    pushVector(state, 1, 0, 0);
    lua_setfield(state, -2, "xAxis");
    pushVector(state, 0, 1, 0);
    lua_setfield(state, -2, "yAxis");
    pushVector(state, 0, 0, 1);
    lua_setfield(state, -2, "zAxis");
    lua_setglobal(state, "Vector3");

    lua_newtable(state);
    setTableClosure(state, "new", colorNew, nullptr);
    setTableClosure(state, "fromRGB", colorFromRgb, nullptr);
    setTableClosure(state, "FromRGB", colorFromRgb, nullptr);
    lua_setglobal(state, "Color3");

    lua_newtable(state);
    setTableClosure(state, "new", cframeNew, nullptr);
    setTableClosure(state, "Angles", cframeAngles, nullptr);
    setTableClosure(state, "fromOrientation", cframeAngles, nullptr);
    lua_setglobal(state, "CFrame");

    removeGlobal(state, "debug");
    removeGlobal(state, "dofile");
    removeGlobal(state, "loadfile");
    removeGlobal(state, "os");

    luaL_sandbox(state);
    lua_callbacks(state)->userdata = &context;
    lua_callbacks(state)->interrupt = executionInterrupt;
    lua_callbacks(state)->debugbreak = breakpointCallback;

    size_t bytecodeLength = 0;
    lua_CompileOptions compileOptions{};
    compileOptions.optimizationLevel = 0;
    compileOptions.debugLevel = 2;
    char* bytecode = luau_compile(source, sourceLength, &compileOptions, &bytecodeLength);
    if (!bytecode)
    {
        result.output = "Error: Luau compilation failed.";
        lua_close(state);
        return result;
    }

    const int loadStatus = luau_load(state, "=playground", bytecode, bytecodeLength, 0);
    std::free(bytecode);
    if (loadStatus == 0 && lua_isfunction(state, -1))
    {
        for (int line : context.breakpoints)
        {
            if (line > 0)
                lua_breakpoint(state, -1, line, 1);
        }
    }
    int status = loadStatus;
    if (status == 0)
        status = lua_pcall(state, 0, 0, 0);
    if (status == 0)
        fireHeartbeat(context, state);

    if (status != 0)
    {
        if (context.breakpointLine > 0)
        {
            lua_settop(state, 0);
            context.output += "Paused at breakpoint, line "
                    + std::to_string(context.breakpointLine) + ".";
        }
        else
        {
            const char* error = lua_tostring(state, -1);
            if (!context.output.empty() && context.output.back() != '\n')
                appendOutput(context, "\n", 1);
            appendOutput(context, error ? error : "Unknown Luau error",
                    error ? std::strlen(error) : 17);
        }
    }

    result.breakpointLine = context.breakpointLine;
    result.output = std::move(context.output);
    result.parts = collectScene(state, context);
    lua_close(state);
    return result;
}
}
