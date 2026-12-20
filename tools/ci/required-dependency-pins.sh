#!/usr/bin/env bash
# Required runtime mod pins check (John, Dec 20 2026). Run from the repository root.
#
# Fails while any required pin in gradle.properties is still PENDING (the Layered Block Slopes
# add-on until its first usable release), so a PR that would make DIV require an unsatisfiable
# dependency cannot pass CI. For every pin that is filled in, it downloads the release asset
# fresh from its canonical (post-rename) GitHub repo path with no cache, checks its sha512, checks
# the jar's own neoforge.mods.toml declares the expected loader ID and version, and checks that
# DIV's neoforge.mods.toml has a required entry for each mod DIV declares directly.
set -euo pipefail

props=gradle.properties
toml=src/main/resources/META-INF/neoforge.mods.toml
prop() { grep -E "^$1=" "$props" | head -n1 | cut -d= -f2-; }

fail=0
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Immersive Vehicles: keep the existing requirement exactly as it is.
if ! tr -d '\r' < "$toml" | grep -Pzo 'modId="mts"\ntype="required"\nversionRange="\[24\.0\.0,25\)"' > /dev/null; then
  echo "::error::neoforge.mods.toml no longer requires Immersive Vehicles (mts) [24.0.0,25)"
  fail=1
fi

# name|modid|repo|version|asset|sha512|declared-by-DIV
rows=(
  "Layered Block Generation|smoothslopes|layered-block-generation|$(prop layeredblockgeneration_version)|smoothslopes-$(prop layeredblockgeneration_version).jar|$(prop layeredblockgeneration_sha512)|yes"
  "Layered Blocks|layeredslopes|layered-blocks|$(prop layeredblocks_version)|layeredslopes-$(prop layeredblocks_version).jar|$(prop layeredblocks_sha512)|no"
  "Layered Block Slopes|$(prop layeredblockslopes_modid)|layered-block-slopes|$(prop layeredblockslopes_version)|$(prop layeredblockslopes_asset)|$(prop layeredblockslopes_sha512)|yes"
)

for row in "${rows[@]}"; do
  IFS='|' read -r name modid repo version asset sha declared <<< "$row"
  if [[ "$modid|$version|$asset|$sha" == *PENDING* ]]; then
    echo "::error::$name pins are still PENDING in gradle.properties; DIV cannot require it until its first usable release is pinned (loader ID, version, asset, sha512)"
    fail=1
    continue
  fi
  url="https://github.com/brooswit-minecraft/$repo/releases/download/v$version/$asset"
  if ! curl -fsSL -H 'Cache-Control: no-cache' -o "$work/$asset" "$url"; then
    echo "::error::$name: could not download $url"
    fail=1
    continue
  fi
  actual="$(sha512sum "$work/$asset" | cut -d' ' -f1)"
  if [[ "$actual" != "$sha" ]]; then
    echo "::error::$name: sha512 mismatch for $url (got $actual)"
    fail=1
    continue
  fi
  jar_toml="$(unzip -p "$work/$asset" META-INF/neoforge.mods.toml)"
  if ! grep -qE "^modId=\"$modid\"" <<< "$jar_toml"; then
    echo "::error::$name: $asset does not declare loader ID $modid"
    fail=1
  fi
  if ! grep -qE "^version=\"$version\"" <<< "$jar_toml"; then
    echo "::error::$name: $asset does not declare version $version"
    fail=1
  fi
  if grep -qE '^ *modId="dynamicimmersivevehicles"' <<< "$jar_toml"; then
    echo "::error::$name: $asset depends on DIV, which would make a dependency cycle"
    fail=1
  fi
  if [[ "$declared" == yes ]]; then
    if ! tr -d '\r' < "$toml" | grep -Pzo "modId=\"$modid\"\ntype=\"required\"" > /dev/null; then
      echo "::error::$name: DIV's neoforge.mods.toml has no required entry for $modid"
      fail=1
    fi
  fi
  echo "ok: $name ($modid) $version from $url, sha512 matches"
done

exit "$fail"
