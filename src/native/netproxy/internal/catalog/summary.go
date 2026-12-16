package catalog

import (
	"context"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"

	"encoding/json/jsontext"
	json "encoding/json/v2"
)

// ReadGroupSummary 读取指定分组的持久化摘要，不读取其他分组的 Provider 内容。
func ReadGroupSummary(ctx context.Context, root, groupID, progressDir string) (GroupSummary, error) {
	if strings.TrimSpace(root) == "" || !isValidGroupID(groupID) {
		return GroupSummary{}, errors.New("Catalog 根目录或分组 ID 无效")
	}
	if err := ctx.Err(); err != nil {
		return GroupSummary{}, err
	}
	release, err := acquireCatalogRootAndRecover(ctx, root)
	if err != nil {
		return GroupSummary{}, err
	}
	defer release()

	metadata, err := LoadMetadataLocked(filepath.Join(root, groupID, "meta.json"), groupID)
	if errors.Is(err, os.ErrNotExist) {
		return GroupSummary{}, fmt.Errorf("资源分组不存在: %s", groupID)
	}
	if err != nil {
		return GroupSummary{}, fmt.Errorf("读取分组 %s 元数据失败: %w", groupID, err)
	}
	summary := summaryForMetadata(metadata, progressDir, metadata.NodeCount)

	providerPath := filepath.Join(root, groupID, "provider.json")
	if info, err := os.Stat(providerPath); err != nil || !info.Mode().IsRegular() {
		summary.NodeCount = 0
		if err == nil {
			err = errors.New("Provider 不是普通文件")
		}
		return summary, fmt.Errorf("读取资源分组 %s Provider 失败: %w", groupID, err)
	}
	return summary, nil
}

func parseActiveProgress(content []byte) (jsontext.Value, bool) {
	var state struct {
		Stage string `json:"stage"`
	}
	if json.Unmarshal(content, &state) == nil {
		switch state.Stage {
		case "download", "convert", "validate", "apply":
			return content, true
		}
	}
	return nil, false
}

// loadActiveProgress 预先扫描一次进度目录，避免多分组扫描时对不存在的进度文件逐个发起系统调用。
func loadActiveProgress(progressDir string) map[string]jsontext.Value {
	if progressDir == "" {
		return nil
	}
	entries, err := os.ReadDir(progressDir)
	if err != nil || len(entries) == 0 {
		return nil
	}
	const suffix = ".progress.json"
	var active map[string]jsontext.Value
	for _, entry := range entries {
		if entry.IsDir() {
			continue
		}
		id, ok := strings.CutSuffix(entry.Name(), suffix)
		if !ok || id == "" {
			continue
		}
		content, err := os.ReadFile(filepath.Join(progressDir, entry.Name()))
		if err != nil {
			continue
		}
		if progress, valid := parseActiveProgress(content); valid {
			if active == nil {
				active = make(map[string]jsontext.Value, len(entries))
			}
			active[id] = progress
		}
	}
	return active
}

func summaryForMetadata(metadata Metadata, progressDir string, nodeCount int) GroupSummary {
	progress := nullJSONValue
	if progressDir != "" {
		if content, err := os.ReadFile(filepath.Join(progressDir, metadata.ID+".progress.json")); err == nil {
			if parsed, valid := parseActiveProgress(content); valid {
				progress = parsed
			}
		}
	}
	return buildGroupSummary(metadata, progress, nodeCount)
}

func summaryForMetadataWithMap(metadata Metadata, activeProgress map[string]jsontext.Value, nodeCount int) GroupSummary {
	progress := nullJSONValue
	if activeProgress != nil {
		if value, ok := activeProgress[metadata.ID]; ok {
			progress = value
		}
	}
	return buildGroupSummary(metadata, progress, nodeCount)
}

func buildGroupSummary(metadata Metadata, progress jsontext.Value, nodeCount int) GroupSummary {
	return GroupSummary{
		ID: metadata.ID, Name: metadata.Name, RuntimeTag: metadata.Name, Type: metadata.Type,
		NodeCount: nodeCount, Revision: metadata.Revision,
		AutoUpdate: metadata.AutoUpdate, UpdateInterval: metadata.UpdateInterval,
		UpdateViaProxy: metadata.UpdateViaProxy, Usage: metadata.Usage,
		ProfileTitle: metadata.ProfileTitle, ProfileWebPageURL: metadata.ProfileWebPageURL,
		LastAttemptAt: metadata.LastAttemptAt, LastSuccessAt: metadata.LastSuccessAt,
		NextUpdateAt: metadata.NextUpdateAt, LastError: metadata.LastError,
		UpdatedAt: metadata.UpdatedAt, Progress: progress,
	}
}
