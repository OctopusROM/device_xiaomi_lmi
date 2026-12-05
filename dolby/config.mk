# SPDX-License-Identifier: Apache-2.0

# The lmi manifest adds the DolbyAtmos app; builds without it stay unchanged.
TARGET_LMI_DOLBY ?= $(if $(wildcard packages/apps/DolbyAtmos/Android.bp),true,false)
