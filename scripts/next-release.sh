#!/usr/bin/env bash
# Prints the release notes that GitHub would generate if the master branch were released now,
# followed by the merged pull requests whose Upgrade Notes have to be added to them by hand.
# Nothing is created on GitHub. Requires the gh command and write access to the repository.
set -euo pipefail

repo=domaframework/doma
previous=$(gh api "repos/$repo/releases/latest" --jq .tag_name)

# The tag does not exist yet. "master" stands in for it, so that the "Full Changelog" link works.
gh api "repos/$repo/releases/generate-notes" \
  -f tag_name=master \
  -f target_commitish=master \
  -f previous_tag_name="$previous" \
  --jq .body

# Count from the release commit, not from the publication of the release,
# so that pull requests merged while the release was still a draft are not missed.
since=$(gh api "repos/$repo/commits/$previous" --jq .commit.committer.date)
upgrade_notes=$(gh api -X GET search/issues \
  -f q="repo:$repo is:pr is:merged base:master label:upgrade-note merged:>$since" \
  -F per_page=100 \
  --jq '.items[] | "* \(.title) in \(.html_url)"')

printf '\n## Pull requests labeled upgrade-note\n\n%s\n' "${upgrade_notes:-None}"
