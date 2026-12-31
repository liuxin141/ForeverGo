// The check of lsfg_delta_wiring_test.cpp for the Legacy layer: both variants of lsfg-vk's LSFG 3.1 run through their public
// calls on a Vulkan that only records which images each shader reads and writes. tools/build_lsfg_layer.sh runs it.
#undef NDEBUG
#include <cassert>
#include <cstdio>
#include <cstring>
#include <map>
#include <set>
#include <string>
#include <vector>
#include <volk.h>

#include "lsfg_3_1.hpp"
#include "lsfg_3_1p.hpp"

namespace {

using Images = std::vector<uint64_t>;

struct Bound {
    Images in, out;
    uint64_t buffer{};
};

struct Step {
    std::string shader;
    Images in, out;
    uint32_t firstIterS;
};

constexpr size_t LEVELS = 7, FIRST_DELTA = 4, DELTAS = 3;

uint64_t next = 0x1000, pipeline, set;
std::map<uint64_t, uint64_t> imageOf, memoryOf;
std::map<uint64_t, std::string> shaderOf;
std::map<uint64_t, Bound> sets;
std::map<uint64_t, std::vector<uint32_t>> memory;
std::set<uint64_t> unsynced;
std::vector<Step> steps;

template <typename T> uint64_t key(T handle) { return (uint64_t)handle; }
template <typename T> VkResult make(T* out) { return *out = (T)(next += 0x10), VK_SUCCESS; }

VKAPI_ATTR VkResult VKAPI_CALL create(VkDevice, const void*, const VkAllocationCallbacks*, uint64_t* o) { return make(o); }
VKAPI_ATTR VkResult VKAPI_CALL nothing() { return VK_SUCCESS; }

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL deviceProc(VkDevice, const char* name);

#define STUB(name, ...) if (!strcmp(asked, "vk" #name)) return (PFN_vkVoidFunction)(PFN_vk##name)__VA_ARGS__
VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL proc(VkInstance, const char* asked) {
    STUB(GetDeviceProcAddr, deviceProc);
    STUB(CreateImageView, [](VkDevice, const VkImageViewCreateInfo* info, const VkAllocationCallbacks*, VkImageView* o) {
        make(o);
        imageOf[key(*o)] = key(info->image);
        return VK_SUCCESS;
    });
    STUB(CreateShaderModule, [](VkDevice, const VkShaderModuleCreateInfo* info, const VkAllocationCallbacks*, VkShaderModule* o) {
        make(o);
        shaderOf[key(*o)] = (const char*)info->pCode;
        return VK_SUCCESS;
    });
    STUB(CreateComputePipelines, [](VkDevice, VkPipelineCache, uint32_t, const VkComputePipelineCreateInfo* info, const VkAllocationCallbacks*, VkPipeline* o) {
        make(o);
        shaderOf[key(*o)] = shaderOf.at(key(info->stage.module));
        return VK_SUCCESS;
    });
    STUB(GetPhysicalDeviceMemoryProperties, [](VkPhysicalDevice, VkPhysicalDeviceMemoryProperties* p) {
        *p = {};
        p->memoryTypeCount = p->memoryHeapCount = 1;
        p->memoryTypes[0].propertyFlags = ~0u;
    });
    STUB(GetImageMemoryRequirements, [](VkDevice, VkImage, VkMemoryRequirements* r) { *r = {256, 16, 1}; });
    STUB(GetBufferMemoryRequirements, [](VkDevice, VkBuffer, VkMemoryRequirements* r) { *r = {256, 16, 1}; });
    STUB(AllocateMemory, [](VkDevice, const VkMemoryAllocateInfo*, const VkAllocationCallbacks*, VkDeviceMemory* o) {
        make(o);
        memory[key(*o)].resize(64);
        return VK_SUCCESS;
    });
    STUB(BindBufferMemory, [](VkDevice, VkBuffer b, VkDeviceMemory m, VkDeviceSize) { return memoryOf[key(b)] = key(m), VK_SUCCESS; });
    STUB(MapMemory, [](VkDevice, VkDeviceMemory m, VkDeviceSize, VkDeviceSize, VkMemoryMapFlags, void** p) { return *p = memory.at(key(m)).data(), VK_SUCCESS; });
    STUB(AllocateCommandBuffers, [](VkDevice, const VkCommandBufferAllocateInfo*, VkCommandBuffer* o) { return make(o); });
    STUB(AllocateDescriptorSets, [](VkDevice, const VkDescriptorSetAllocateInfo*, VkDescriptorSet* o) { return make(o); });
    STUB(UpdateDescriptorSets, [](VkDevice, uint32_t count, const VkWriteDescriptorSet* w, uint32_t, const VkCopyDescriptorSet*) {
        for (; count; --count, ++w) {
            Bound& bound = sets[key(w->dstSet)];
            if (w->descriptorType == VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER) bound.buffer = key(w->pBufferInfo->buffer);
            if (w->descriptorType == VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE) bound.in.push_back(imageOf.at(key(w->pImageInfo->imageView)));
            if (w->descriptorType == VK_DESCRIPTOR_TYPE_STORAGE_IMAGE) bound.out.push_back(imageOf.at(key(w->pImageInfo->imageView)));
        }
    });
    STUB(CmdPipelineBarrier, [](VkCommandBuffer, VkPipelineStageFlags, VkPipelineStageFlags, VkDependencyFlags, uint32_t, const VkMemoryBarrier*, uint32_t,
                                const VkBufferMemoryBarrier*, uint32_t count, const VkImageMemoryBarrier* b) {
        for (; count; --count, ++b)
            if ((b->srcAccessMask & VK_ACCESS_SHADER_WRITE_BIT) && (b->dstAccessMask & VK_ACCESS_SHADER_READ_BIT)) unsynced.erase(key(b->image));
    });
    STUB(CmdBindPipeline, [](VkCommandBuffer, VkPipelineBindPoint, VkPipeline p) { pipeline = key(p); });
    STUB(CmdBindDescriptorSets, [](VkCommandBuffer, VkPipelineBindPoint, VkPipelineLayout, uint32_t, uint32_t, const VkDescriptorSet* s, uint32_t,
                                   const uint32_t*) { set = key(*s); });
    STUB(CmdDispatch, [](VkCommandBuffer, uint32_t, uint32_t, uint32_t) {
        const auto& [in, out, buffer] = sets.at(set);
        for (uint64_t image : in) assert(!unsynced.count(image));
        unsynced.insert(out.begin(), out.end());
        steps.push_back({shaderOf.at(pipeline), in, out, buffer ? memory.at(memoryOf.at(buffer))[3] : 0});
    });
    return !strncmp(asked, "vkCreate", 8) ? (PFN_vkVoidFunction)create : (PFN_vkVoidFunction)nothing;
}

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL deviceProc(VkDevice, const char* name) { return proc(nullptr, name); }

/** One generated frame. The own motion and gamma are always the last images a shader reads, in both variants. */
void check(const std::string& prefix, size_t generation, size_t count) {
    const auto of = [&](const char* name, size_t perFrame) {
        std::vector<Step> found;
        for (const Step& step : steps)
            if (step.shader == prefix + name) found.push_back(step);
        assert(found.size() == perFrame * count);
        return std::vector<Step>(found.begin() + generation * perFrame, found.begin() + (generation + 1) * perFrame);
    };
    const auto gamma = of("gamma[4]", LEVELS), start = of("delta[0]", DELTAS), motion = of("delta[4]", DELTAS);
    const auto detailStart = of("delta[5]", DELTAS), detail = of("delta[9]", DELTAS);
    std::set<uint64_t> written;
    for (const Step& step : steps) written.insert(step.out.begin(), step.out.end());

    for (size_t i = 0; i < DELTAS; ++i) {
        const uint64_t own = i ? motion[i - 1].out[0] : start[i].in.back();
        assert(i || !written.count(own));
        assert(start[i].in.back() == own && motion[i].in.end()[-2] == own && detailStart[i].in.back() == own);
        assert(detailStart[i].in.end()[-2] == gamma[FIRST_DELTA + i - 1].out[0]);
        assert(detail[i].in.back() == (i ? detail[i - 1].out[0] : own));
        for (const Step& step : {start[i], motion[i], detailStart[i], detail[i]}) assert(step.firstIterS == (i == 0));
    }
}

#define RUN(ns, prefix) \
    for (size_t count = 1; count <= 3; ++count) { \
        ns::initializeExternal(proc, (VkInstance)1, (VkPhysicalDevice)1, (VkDevice)1, 0, (VkQueue)1, false, 0.8f, count, \
                               [](const std::string& name) { return std::vector<uint8_t>(name.c_str(), name.c_str() + name.size() + 1); }); \
        const int fromImages = ns::createContextFromImages((VkImage)0x100, (VkImage)0x200, std::vector<VkImage>(count, (VkImage)0x300), {256, 128}, VK_FORMAT_R8G8B8A8_UNORM); \
        const int fromFiles = ns::createContext(-1, -1, std::vector<int>(count, -1), {256, 128}, VK_FORMAT_R8G8B8A8_UNORM); \
        for (int context : {fromImages, fromFiles}) \
            for (int frame = 0; frame < 3; ++frame) { \
                steps.clear(); \
                ns::presentContext(context, -1, {}); \
                for (size_t generation = 0; generation < count; ++generation) check(prefix, generation, count); \
            } \
        ns::finalize(); \
    }

}

int main() {
    RUN(LSFG_3_1, "")
    RUN(LSFG_3_1P, "p_")
    puts("lsfg layer wiring: ok");
}
