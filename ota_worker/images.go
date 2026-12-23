package main

import (
	"os"
	"path/filepath"
	"slices"
	"strings"
)

func rawImages(work string) (map[string]int64, error) {
	entries, err := os.ReadDir(filepath.Join(work, "raw"))
	if err != nil {
		return nil, err
	}
	images := make(map[string]int64)
	for _, entry := range entries {
		name, ok := strings.CutSuffix(entry.Name(), ".img")
		if !ok {
			continue
		}
		info, err := entry.Info()
		if err != nil {
			return nil, err
		}
		if !validName.MatchString(name) || !info.Mode().IsRegular() || info.Size() <= 0 {
			return nil, trErrf("Ảnh OTA rỗng hoặc không hợp lệ: %s", "Empty or invalid OTA image: %s", entry.Name())
		}
		images[name] = info.Size()
	}
	if len(images) == 0 {
		return nil, trErr("Không có ảnh IMG đã tách từ payload.bin", "No IMG files extracted from payload.bin")
	}
	return images, nil
}

func imageSources(p *plan, raw map[string]int64) error {
	if len(p.Images) != len(raw) {
		return trErr("Danh sách phân vùng đích chưa bao gồm toàn bộ ảnh OTA", "Target partition list does not cover all OTA images")
	}
	for i := range p.Images {
		image := &p.Images[i]
		size, ok := raw[image.Name]
		if !ok {
			return trErrf("Thiếu ảnh OTA gốc: %s.img", "Missing original OTA image: %s.img", image.Name)
		}
		image.Rebuilt = slices.Contains(partitions, image.Name)
		image.ImageBytes = size
		if image.Rebuilt {
			image.ImageBytes = image.Bytes
		}
		if image.ImageBytes > image.Bytes {
			return trErrf("%s.img lớn hơn phân vùng %s_%s (%d > %d byte)", "%s.img is larger than partition %s_%s (%d > %d bytes)", image.Name, image.Name, p.Slot, image.ImageBytes, image.Bytes)
		}
	}
	return nil
}

func (t target) imagePath(work string) string {
	dir := "raw"
	if t.Rebuilt {
		dir = "rebuilt"
	}
	return filepath.Join(work, dir, t.Name+".img")
}
