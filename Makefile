CXX_HOST ?= g++
CXXFLAGS_HOST ?= -std=c++17 -Wall -Wextra -Isrc -O2

CXX_WIN ?= x86_64-w64-mingw32-g++
WINDRES ?= x86_64-w64-mingw32-windres
CXXFLAGS_WIN ?= -std=c++17 -O2 -Isrc -DUNICODE -D_UNICODE
LDFLAGS_WIN ?= -mwindows -municode -static -static-libgcc -static-libstdc++
LDLIBS_WIN ?= -lgdiplus -ldwmapi -luser32 -lgdi32 -lshell32 -lcomctl32 -lole32 -luuid -lwinmm -lwinhttp -lbcrypt

BUILD_DIR := build
WIN_OBJ_DIR := $(BUILD_DIR)/win

TEST_SRCS := tests/test_snow.cpp src/config.cpp src/window_tracker.cpp src/snow_sim.cpp src/updater_core.cpp
HDR_DEPS := $(sort $(wildcard src/*.hpp))

WIN_SRCS := $(sort $(wildcard src/*.cpp))
WIN_OBJS := $(patsubst src/%.cpp,$(WIN_OBJ_DIR)/%.o,$(WIN_SRCS))
WIN_DEPS := $(WIN_OBJS:.o=.d)
RES_OBJ := $(WIN_OBJ_DIR)/resources.o

ANDROID_CORE_SRCS := \
	android/src/com/alexanderstarchenko/newyearvibe/AppConfig.java \
	android/src/com/alexanderstarchenko/newyearvibe/ShakeDetector.java \
	android/src/com/alexanderstarchenko/newyearvibe/SnowSim3D.java \
	android/src/com/alexanderstarchenko/newyearvibe/UpdateLogic.java
ANDROID_TEST_SRC := android/tests/TestAndroidCore.java
ANDROID_ALL_SRCS := $(sort $(wildcard android/src/com/alexanderstarchenko/newyearvibe/*.java))
ANDROID_RES_FILES := $(sort $(shell find android/res -type f 2>/dev/null))

.PHONY: all test test-android windows android clean

all: windows android

test: $(BUILD_DIR)/test_snow
	./$(BUILD_DIR)/test_snow

$(BUILD_DIR)/test_snow: $(TEST_SRCS) $(HDR_DEPS)
	@mkdir -p $(dir $@)
	$(CXX_HOST) $(CXXFLAGS_HOST) $(TEST_SRCS) -o $@

test-android: $(ANDROID_CORE_SRCS) $(ANDROID_TEST_SRC)
	@mkdir -p $(BUILD_DIR)/android-test
	javac -encoding UTF-8 -source 11 -target 11 -Xlint:all,-options -d $(BUILD_DIR)/android-test $(ANDROID_CORE_SRCS) $(ANDROID_TEST_SRC)
	java -cp $(BUILD_DIR)/android-test TestAndroidCore

windows: $(BUILD_DIR)/NewYearVibe.exe

android: $(BUILD_DIR)/NewYearVibe.apk

$(BUILD_DIR)/NewYearVibe.apk: android/AndroidManifest.xml android/build_apk.sh $(ANDROID_ALL_SRCS) $(ANDROID_RES_FILES)
	bash android/build_apk.sh

$(BUILD_DIR)/NewYearVibe.exe: $(WIN_OBJS) $(RES_OBJ)
	@if [ -z "$(WIN_SRCS)" ]; then echo "Error: no src/*.cpp files found"; exit 1; fi
	@mkdir -p $(dir $@)
	$(CXX_WIN) $(CXXFLAGS_WIN) $(LDFLAGS_WIN) $(WIN_OBJS) $(RES_OBJ) -o $@ $(LDLIBS_WIN)

$(WIN_OBJ_DIR)/%.o: src/%.cpp
	@mkdir -p $(dir $@)
	$(CXX_WIN) $(CXXFLAGS_WIN) -MMD -MP -c $< -o $@

$(RES_OBJ): src/resources.rc assets/app.ico assets/app.manifest assets/fireplace.wav
	@mkdir -p $(dir $@)
	$(WINDRES) -I. -Iassets -i $< -O coff -o $@

clean:
	rm -rf $(BUILD_DIR)

-include $(WIN_DEPS)
