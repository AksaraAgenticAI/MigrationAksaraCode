//go:build !windows

// Package safeexec provides PATH lookup without Go's faccessat2(AT_EACCESS).
// Android's host seccomp policy blocks that syscall for Linux guest binaries.
package safeexec

import (
	"os"
	"os/exec"
	"path/filepath"
	"strings"
)

func LookPath(file string) (string, error) {
	if file == "" {
		return "", &exec.Error{Name: file, Err: exec.ErrNotFound}
	}
	if strings.ContainsRune(file, os.PathSeparator) {
		return executable(file)
	}
	for _, dir := range filepath.SplitList(os.Getenv("PATH")) {
		if dir == "" {
			dir = "."
		}
		if candidate, err := executable(filepath.Join(dir, file)); err == nil {
            if !filepath.IsAbs(dir) { return candidate, &exec.Error{Name: file, Err: exec.ErrDot} }
			return candidate, nil
		}
	}
	return "", &exec.Error{Name: file, Err: exec.ErrNotFound}
}

func executable(path string) (string, error) {
	info, err := os.Stat(path)
	if err != nil {
		return "", err
	}
	if !info.Mode().IsRegular() || info.Mode().Perm()&0111 == 0 {
		return "", os.ErrPermission
	}
	absolute, err := filepath.Abs(path)
	if err != nil {
		return "", err
	}
	return absolute, nil
}
