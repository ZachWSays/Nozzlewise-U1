//go:build !windows

package tailnet

import _ "tailscale.com/feature/androidbin" // interface list, DNS and CA roots inside Android's sandbox
