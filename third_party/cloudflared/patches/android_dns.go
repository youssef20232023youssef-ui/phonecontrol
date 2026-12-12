package main

// Android has no /etc/resolv.conf, so Go's resolver would query 127.0.0.1:53 and fail.
// This file is copied into cmd/cloudflared at build time (third_party/cloudflared/build.sh):
// when resolv.conf is missing, force the pure-Go resolver and dial public DNS servers directly.

import (
	"context"
	"net"
	"os"
	"time"
)

func init() {
	if _, err := os.Stat("/etc/resolv.conf"); err == nil {
		return
	}
	d := &net.Dialer{Timeout: 5 * time.Second}
	servers := []string{"1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"}
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			var last error
			for _, s := range servers {
				c, err := d.DialContext(ctx, network, s)
				if err == nil {
					return c, nil
				}
				last = err
			}
			return nil, last
		},
	}
}
