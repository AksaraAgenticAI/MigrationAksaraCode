package safeexec

import (
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"testing"
)

func makeFile(t *testing.T, dir, name string, mode os.FileMode) string {
	t.Helper()
	path := filepath.Join(dir, name)
	if err := os.WriteFile(path, []byte("#!/bin/sh\nexit 0\n"), mode); err != nil {
		t.Fatal(err)
	}
	return path
}

func TestLookPathReturnsAbsoluteExecutableWithoutExecLookPath(t *testing.T) {
	dir := t.TempDir()
	want := makeFile(t, dir, "git", 0755)
	t.Setenv("PATH", dir)
	got, err := LookPath("git")
	if err != nil {
		t.Fatal(err)
	}
	absolute, err := filepath.Abs(want)
	if err != nil {
		t.Fatal(err)
	}
	if got != absolute {
		t.Fatalf("LookPath() = %q, want %q", got, absolute)
	}
}

func TestLookPathSkipsDirectoriesAndNonExecutables(t *testing.T) {
	dir := t.TempDir()
	if err := os.Mkdir(filepath.Join(dir, "git"), 0755); err != nil {
		t.Fatal(err)
	}
	makeFile(t, dir, "not-executable", 0644)
	t.Setenv("PATH", dir)
	if _, err := LookPath("git"); !errors.Is(err, exec.ErrNotFound) {
		t.Fatalf("directory should not resolve, got %v", err)
	}
	if _, err := LookPath("not-executable"); !errors.Is(err, exec.ErrNotFound) {
		t.Fatalf("non-executable should not resolve, got %v", err)
	}
}

func TestLookPathHonorsPathOrderAndExplicitPaths(t *testing.T) {
	first, second := t.TempDir(), t.TempDir()
	want := makeFile(t, first, "git", 0755)
	makeFile(t, second, "git", 0755)
	t.Setenv("PATH", first+string(os.PathListSeparator)+second)
	got, err := LookPath("git")
	if err != nil {
		t.Fatal(err)
	}
	absolute, _ := filepath.Abs(want)
	if got != absolute {
		t.Fatalf("PATH order not preserved: got %q want %q", got, absolute)
	}
	got, err = LookPath(filepath.Join(second, "git"))
	if err != nil {
		t.Fatal(err)
	}
	if got != filepath.Join(second, "git") {
		t.Fatalf("explicit path changed: %q", got)
	}
}

func TestLookPathRejectsRelativePathEntries(t *testing.T) {
    cwd, err := os.Getwd()
    if err != nil { t.Fatal(err) }
    dir := t.TempDir()
    makeFile(t, dir, "git", 0755)
    if err := os.Chdir(dir); err != nil { t.Fatal(err) }
    t.Cleanup(func() { if err := os.Chdir(cwd); err != nil { t.Error(err) } })
    t.Setenv("PATH", ".")
    if _, err := LookPath("git"); !errors.Is(err, exec.ErrDot) {
        t.Fatalf("relative executable must fail closed: %v", err)
    }
}
