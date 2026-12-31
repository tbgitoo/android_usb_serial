# A8-H H4-B proposed cleanup manifest (NOT EXECUTED)

**Precondition:** H5 user sign-off + explicit approval. **Rollback:** restore from `~/experiments/ARCHIVE/baseline-trees/*.tgz` and `config-snapshots/`.

| Path | Class | Est. size | Action (proposed) | Evidence |
|------|-------|-----------|-------------------|----------|
| `manager/tests/fixtures/*.json` | Duplicate fixtures | small | Remove after H5 confirms shared tree sole source | Same bytes as `tests/fixtures/usb_enumeration/` |
| `app/src/test/resources/fixtures/*.json` | Duplicate fixtures | small | Remove in H4-B only | Gradle now includes shared tree |
| `manager/scripts/a7|a8|g1r-interactive-*.sh` | Superseded copies | small | Keep until H4-B; optional remove if `tests/integration/tablet/` validated | Duplicates of integration paths |
| `manager/bin/*_test`, `mock_g1r_bridge` | Generated (tracked today) | medium | Untrack via `.gitignore` in H4-B | Rebuilt by `make test` |
| `~/go` module cache | Cache | ~585M | **REVIEW** only — separate approval | Not required for runtime |
| `~/.cache` | Cache | ~358M | **REVIEW** only | |
| Experiment baseline trees | Evidence | ~45M | **KEEP** in place + ARCHIVE tgz | User-verified milestones |

**Prohibited without approval:** delete `~/experiments/a7|a8|a9|g1r|serialusb-a4t` originals; merge `inventory.yaml` files; install patched serial-discovery into M1 slot (A10).