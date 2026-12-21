// Copyright (c) Tailscale Inc & contributors
// SPDX-License-Identifier: BSD-3-Clause

// Sofaly: replaces vendor/tailscale.com/net/netmon/polling.go of tailscale.com v1.104.6 at build time
// (compilarTunel in app/build.gradle.kts vendors the module and copies this file over). Only Receive changed.
//
// Why: the tunnel is built with GOOS=linux (android/arm needs cgo), so on the TV the netlink monitor is denied by
// SELinux and netmon falls back to this poller every 10 s. Each full check tries netlink twice and /proc/net/route
// (all denied for apps: 3 SELinux denials every 10 s, 18 a minute, all day). Upstream only slows it down for
// GOOS=android (10 min), which we can't use.
//
// What: every 10 s a cheap probe (one UDP socket, connect without sending, read the local address; nothing denied)
// asks "did the outbound IPv4/IPv6 change?". Only a change, or 10 minutes without one, wakes the full check. So a
// Wi-Fi drop or a new IP is still seen within ~10 s, like before.

package netmon

import (
	"bytes"
	"errors"
	"net"
	"os"
	"runtime"
	"sync"
	"time"

	"tailscale.com/types/logger"
)

func newPollingMon(logf logger.Logf, m *Monitor) (osMon, error) {
	return &pollingMon{
		logf: logf,
		m:    m,
		stop: make(chan struct{}),
	}, nil
}

// pollingMon is a bad but portable implementation of the link monitor
// that works by polling the interface state every 10 seconds, in lieu
// of anything to subscribe to.
type pollingMon struct {
	logf logger.Logf
	m    *Monitor

	closeOnce sync.Once
	stop      chan struct{}

	lastProbe string // outbound addresses seen by the last probe (Sofaly)
}

func (pm *pollingMon) Close() error {
	pm.closeOnce.Do(func() {
		close(pm.stop)
	})
	return nil
}

func (pm *pollingMon) isCloudRun() bool {
	// https: //cloud.google.com/run/docs/reference/container-contract#env-vars
	if os.Getenv("K_REVISION") == "" || os.Getenv("K_CONFIGURATION") == "" ||
		os.Getenv("K_SERVICE") == "" || os.Getenv("PORT") == "" {
		return false
	}
	vers, err := os.ReadFile("/proc/version")
	if err != nil {
		pm.logf("Failed to read /proc/version: %v", err)
		return false
	}
	return string(bytes.TrimSpace(vers)) == "Linux version 4.4.0 #1 SMP Sun Jan 10 15:06:54 PST 2016"
}

// probeInterval is how often the cheap probe runs; fullInterval is the longest wait between full checks.
const (
	probeInterval = 10 * time.Second
	fullInterval  = 10 * time.Minute
)

// outboundProbe returns the local addresses the kernel would use to reach the internet over IPv4 and IPv6.
// A UDP connect sends nothing; it only picks a route and a source address.
func outboundProbe() string {
	var s string
	for _, t := range [][2]string{{"udp4", "8.8.8.8:53"}, {"udp6", "[2001:4860:4860::8888]:53"}} {
		c, err := net.Dial(t[0], t[1])
		if err != nil {
			s += "-|"
			continue
		}
		s += c.LocalAddr().(*net.UDPAddr).IP.String() + "|"
		c.Close()
	}
	return s
}

func (pm *pollingMon) Receive() (message, error) {
	d := 10 * time.Second
	if runtime.GOOS == "android" {
		// We'll have Android notify the link monitor to wake up earlier,
		// so this can go very slowly there, to save battery.
		// https://github.com/tailscale/tailscale/issues/1427
		d = 10 * time.Minute
	} else if pm.isCloudRun() {
		// Cloud Run routes never change at runtime. the containers are killed within
		// 15 minutes by default, set the interval long enough to be effectively infinite.
		pm.logf("monitor polling: Cloud Run detected, reduce polling interval to 24h")
		d = 24 * time.Hour
	} else {
		return pm.receiveProbing()
	}
	timer := time.NewTimer(d)
	defer timer.Stop()
	for {
		select {
		case <-timer.C:
			return unspecifiedMessage{}, nil
		case <-pm.stop:
			return nil, errors.New("stopped")
		}
	}
}

// receiveProbing returns when the outbound addresses change or fullInterval has passed (Sofaly).
func (pm *pollingMon) receiveProbing() (message, error) {
	if pm.lastProbe == "" {
		pm.lastProbe = outboundProbe()
	}
	full := time.NewTimer(fullInterval)
	defer full.Stop()
	tick := time.NewTicker(probeInterval)
	defer tick.Stop()
	for {
		select {
		case <-tick.C:
			if now := outboundProbe(); now != pm.lastProbe {
				pm.lastProbe = now
				return unspecifiedMessage{}, nil
			}
		case <-full.C:
			pm.lastProbe = outboundProbe()
			return unspecifiedMessage{}, nil
		case <-pm.stop:
			return nil, errors.New("stopped")
		}
	}
}
