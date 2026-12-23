package main

import (
	"errors"
	"fmt"
	"os"
	"strings"
)

func isEnglish() bool {
	lang := strings.ToLower(strings.TrimSpace(os.Getenv("OTASLOT_LANG")))
	return lang == "en" || strings.HasPrefix(lang, "en_") || strings.HasPrefix(lang, "en-")
}

func tr(vi, en string) string {
	if isEnglish() {
		return en
	}
	return vi
}

func trErr(vi, en string) error {
	return errors.New(tr(vi, en))
}

func trf(vi, en string, args ...any) string {
	return fmt.Sprintf(tr(vi, en), args...)
}

func trErrf(vi, en string, args ...any) error {
	return fmt.Errorf(tr(vi, en), args...)
}
