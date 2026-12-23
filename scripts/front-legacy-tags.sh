#!/bin/sh
# Applies a dist-tag to the legacy frontend libs of the pnpm workspace, without
# touching package.json nor the catalog of pnpm-workspace.yaml (--no-save: only
# the lockfile and node_modules change). Run by build.sh, in the node container,
# after `pnpm install`.
#
# These libs publish one dist-tag per branch (entcore@feat-XXX...). A build uses
# the tag of its branch when a lib publishes it, and the catalog tag otherwise.
# FRONT_TAG (Jenkins parameter) replaces the branch name.
#
# The libs are read on the Nexus registry (.npmrc) under their @edifice.io name,
# installed under their legacy name through an npm alias (see the catalog).
#
# PNPM_FILTERS (optional, e.g. "--filter ./portal/frontend"): limits the update to
# the projects that build.sh installed for a single module.
#
# Usage: [PNPM_FILTERS=...] scripts/front-legacy-tags.sh <tag>

tag="$1"
if [ -z "$tag" ]; then
  echo "usage: $0 <tag>" >&2
  exit 1
fi

specs=""
# <legacy name>:<name on Nexus>
for entry in entcore:infra-front ode-ts-client:ts-client ode-ngjs-front:ngjs-front \
    ngx-ode-core:ngx-core ngx-ode-sijil:ngx-sijil ngx-ode-ui:ngx-ui; do
  lib=${entry%%:*}
  pkg="@edifice.io/${entry#*:}"
  if grep -q "^  $lib: npm:$pkg@$tag\$" pnpm-workspace.yaml; then
    continue # already the catalog tag, applied by update:edifice
  fi
  # "<pkg>@<tag>": without a version, pnpm view reads the "latest" tag, which
  # the Nexus packages do not have.
  if [ -n "$(pnpm view "$pkg@$tag" version 2>/dev/null)" ]; then
    specs="$specs $lib@npm:$pkg@$tag"
  else
    echo "[front-legacy-tags] no '$tag' tag for $pkg: keeping the catalog version"
  fi
done

if [ -n "$specs" ]; then
  echo "[front-legacy-tags] using:$specs"
  # Word splitting of $specs and $PNPM_FILTERS is intended.
  pnpm --recursive --include-workspace-root $PNPM_FILTERS update $specs --no-save
fi
