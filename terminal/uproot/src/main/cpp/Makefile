# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

ARCH ?= $(shell uname -m)

.PHONY: all clean prebuilt gpu gpu-install install uninstall

all:
	$(MAKE) -C src ARCH=$(ARCH)

prebuilt:
	$(MAKE) -C src prebuilt

gpu:
	$(MAKE) -C gpu all bionic

gpu-install:
	$(MAKE) -C gpu install

install: all
	./install.sh

uninstall:
	./install.sh --uninstall

clean:
	$(MAKE) -C src clean
	$(MAKE) -C gpu clean
	rm -rf uproot prebuilt
