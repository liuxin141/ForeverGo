// SPDX-License-Identifier: GPL-3.0-or-later
// Runs the real LSFG chain on a Vulkan that only records which images each shader reads and writes, and checks that the
// delta passes carry on delta's own motion from level to level, not gamma's.
// Adapted from Droid-Deck/DroidDeck 41a46c1a (GPL-3.0), tools/tests/lsfg_delta_wiring_harness.cpp.
#undef NDEBUG
#include <cassert>
#include <cstdio>
#include <set>

#include "lsfg_chain.hpp"
#include "lsfg_shaders.hpp"

using namespace lsfg;

VkDispatch vkd;

namespace lsfg {
LsfgShaders::~LsfgShaders() = default;
VkShaderModule LsfgShaders::Get(uint32_t id) const { return (VkShaderModule)(uintptr_t)id; }
}

namespace {

using Images = std::vector<uint64_t>;

struct Bound {
    Images in, out;
    uint64_t buffer{};
};

struct Step {
    uint32_t shader;
    Images in, out;
    uint32_t firstIterS;
};

uint64_t next = 0x1000, pipeline, set;
std::map<uint64_t, uint64_t> imageOf;
std::map<uint64_t, uint32_t> shaderOf;
std::map<uint64_t, Bound> sets;
std::map<uint64_t, std::array<uint32_t, 64>> memory;
std::map<uint64_t, uint64_t> memoryOf;
std::set<uint64_t> unsynced;
std::vector<Step> steps;

template <typename T> uint64_t key(T handle) { return (uint64_t)handle; }
template <typename T> VkResult make(T* out) { return *out = (T)(next += 0x10), VK_SUCCESS; }

#define CREATE(name, type) vkd.Create##name = [](VkDevice, const Vk##name##CreateInfo*, const VkAllocationCallbacks*, type* o) { return make(o); }
#define DESTROY(name) vkd.Destroy##name = [](VkDevice, Vk##name, const VkAllocationCallbacks*) {}

void install() {
    CREATE(Image, VkImage);
    CREATE(Buffer, VkBuffer);
    CREATE(Sampler, VkSampler);
    CREATE(DescriptorPool, VkDescriptorPool);
    CREATE(DescriptorSetLayout, VkDescriptorSetLayout);
    CREATE(PipelineLayout, VkPipelineLayout);
    DESTROY(Image);
    DESTROY(ImageView);
    DESTROY(Buffer);
    DESTROY(Sampler);
    DESTROY(DescriptorPool);
    DESTROY(DescriptorSetLayout);
    DESTROY(PipelineLayout);
    DESTROY(Pipeline);
    vkd.CreateImageView = [](VkDevice, const VkImageViewCreateInfo* info, const VkAllocationCallbacks*, VkImageView* o) {
        make(o);
        imageOf[key(*o)] = key(info->image);
        return VK_SUCCESS;
    };
    vkd.CreateComputePipelines = [](VkDevice, VkPipelineCache, uint32_t, const VkComputePipelineCreateInfo* info, const VkAllocationCallbacks*, VkPipeline* o) {
        make(o);
        shaderOf[key(*o)] = (uint32_t)key(info->stage.module);
        return VK_SUCCESS;
    };
    vkd.GetPhysicalDeviceMemoryProperties = [](VkPhysicalDevice, VkPhysicalDeviceMemoryProperties* p) {
        *p = {};
        p->memoryTypeCount = p->memoryHeapCount = 1;
        p->memoryTypes[0].propertyFlags = ~0u;
    };
    vkd.GetImageMemoryRequirements = [](VkDevice, VkImage, VkMemoryRequirements* r) { *r = {256, 16, 1}; };
    vkd.GetBufferMemoryRequirements = [](VkDevice, VkBuffer, VkMemoryRequirements* r) { *r = {256, 16, 1}; };
    vkd.AllocateMemory = [](VkDevice, const VkMemoryAllocateInfo*, const VkAllocationCallbacks*, VkDeviceMemory* o) { return make(o); };
    vkd.FreeMemory = [](VkDevice, VkDeviceMemory, const VkAllocationCallbacks*) {};
    vkd.BindImageMemory = [](VkDevice, VkImage, VkDeviceMemory, VkDeviceSize) { return VK_SUCCESS; };
    vkd.BindBufferMemory = [](VkDevice, VkBuffer b, VkDeviceMemory m, VkDeviceSize) { return memoryOf[key(b)] = key(m), VK_SUCCESS; };
    vkd.MapMemory = [](VkDevice, VkDeviceMemory m, VkDeviceSize, VkDeviceSize, VkMemoryMapFlags, void** p) { return *p = memory[key(m)].data(), VK_SUCCESS; };
    vkd.UnmapMemory = [](VkDevice, VkDeviceMemory) {};
    vkd.AllocateDescriptorSets = [](VkDevice, const VkDescriptorSetAllocateInfo* info, VkDescriptorSet* o) {
        for (uint32_t i = 0; i < info->descriptorSetCount; ++i) make(&o[i]);
        return VK_SUCCESS;
    };
    vkd.UpdateDescriptorSets = [](VkDevice, uint32_t count, const VkWriteDescriptorSet* w, uint32_t, const VkCopyDescriptorSet*) {
        for (; count; --count, ++w) {
            Bound& bound = sets[key(w->dstSet)];
            if (w->descriptorType == VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER) bound.buffer = key(w->pBufferInfo->buffer);
            if (w->descriptorType == VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE) bound.in.push_back(imageOf.at(key(w->pImageInfo->imageView)));
            if (w->descriptorType == VK_DESCRIPTOR_TYPE_STORAGE_IMAGE) bound.out.push_back(imageOf.at(key(w->pImageInfo->imageView)));
        }
    };
    vkd.CmdPipelineBarrier = [](VkCommandBuffer, VkPipelineStageFlags, VkPipelineStageFlags, VkDependencyFlags, uint32_t, const VkMemoryBarrier*, uint32_t,
                                const VkBufferMemoryBarrier*, uint32_t count, const VkImageMemoryBarrier* b) {
        for (; count; --count, ++b)
            if ((b->srcAccessMask & VK_ACCESS_SHADER_WRITE_BIT) && (b->dstAccessMask & VK_ACCESS_SHADER_READ_BIT)) unsynced.erase(key(b->image));
    };
    vkd.CmdBindPipeline = [](VkCommandBuffer, VkPipelineBindPoint, VkPipeline p) { pipeline = key(p); };
    vkd.CmdBindDescriptorSets = [](VkCommandBuffer, VkPipelineBindPoint, VkPipelineLayout, uint32_t, uint32_t, const VkDescriptorSet* s, uint32_t,
                                   const uint32_t*) { set = key(*s); };
    vkd.CmdDispatch = [](VkCommandBuffer, uint32_t, uint32_t, uint32_t) {
        const auto& [in, out, buffer] = sets.at(set);
        for (uint64_t image : in) assert(!unsynced.count(image));
        unsynced.insert(out.begin(), out.end());
        steps.push_back({shaderOf.at(pipeline), in, out, buffer ? memory.at(memoryOf.at(buffer))[3] : 0});
    };
}

std::vector<Step> of(uint32_t shader) {
    std::vector<Step> found;
    for (const Step& step : steps)
        if (step.shader == shader) found.push_back(step);
    return found;
}

void check() {
    const auto gamma = of(285), second = of(286), motion = of(289), detailStart = of(281), detail = of(297);
    assert(gamma.size() == LSFG_MIP_LEVELS && motion.size() == LSFG_DELTA_INSTANCES);
    std::set<uint64_t> written;
    for (const Step& step : steps) written.insert(step.out.begin(), step.out.end());

    for (size_t i = 0; i < LSFG_DELTA_INSTANCES; ++i) {
        // Gamma and delta both start with shader 280; delta's is the one that feeds its second shader.
        Step start{};
        for (const Step& step : of(280))
            if (step.out == second[i].in) start = step;
        assert(start.in.size() == 5);

        const uint64_t own = i ? motion[i - 1].out[0] : start.in[4];
        assert(i || !written.count(own));
        assert(start.in[4] == own && motion[i].in[2] == own && detailStart[i].in[5] == own);
        assert(detailStart[i].in[4] == gamma[LSFG_FIRST_DELTA_LEVEL + i - 1].out[0]);
        assert(detail[i].in[1] == (i ? detail[i - 1].out[0] : own));
        for (const Step& step : {start, motion[i], detailStart[i], detail[i]}) assert(step.firstIterS == (i == 0));
    }
}

}

int main() {
    install();
    const Device device((VkDevice)1, (VkPhysicalDevice)1);
    const LsfgShaders shaders;
    LsfgChain chain(device, shaders, {256, 128}, LSFG_DEFAULT_FORMAT, 0.8f);
    assert(chain.Valid());
    const VkImageView view = (VkImageView)0x200;
    imageOf[key(view)] = 0x100;
    uint64_t frame = 0;
    for (size_t count = 1; count <= LSFG_MAX_GENERATIONS; ++count)
        for (size_t generation = 0; generation < count; ++generation) {
            chain.SetTarget(device, count, generation, 0, view);
            for (size_t history = 0; history < LSFG_HISTORY_SLOTS; ++history, ++frame) {
                steps.clear();
                chain.DispatchShared((VkCommandBuffer)1, frame);
                chain.DispatchGeneration((VkCommandBuffer)1, frame, count, generation, 0, (VkImage)0x100, {64, 32});
                check();
            }
        }
    puts("lsfg delta wiring: ok");
}
