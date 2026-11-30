#!/usr/bin/env bash
# Exports the material intake (materials.intake_submission / intake_file) from the deployed database
# into a folder: one sub-folder per submission with its files and a submission.json holding who
# submitted it, what they accepted (terms version and hash, consents) and when.
#
# There is deliberately no web page for this: only someone with shell access to the VM can read
# other people's submissions. Run it on the VM, then copy the folder off with scp.
#
#   sudo infra/scripts/export-intake.sh [target-dir] [since]
#
#   target-dir  default: ./intake-export-<UTC timestamp>
#   since       only submissions created at or after this date, e.g. 2026-12-01 (default: all)
#
# Needs: the running container hestia-postgres (infra/compose.prod.yaml), base64.
#
# Everything stored in these tables was typed or uploaded by users. The script therefore never
# builds SQL from database output: it reads nothing but UUIDs from query results (each checked
# against a strict pattern), passes every value to psql as a variable (:'name', quoted by psql),
# and fetches free text such as file names base64-encoded.
set -euo pipefail

TARGET="${1:-./intake-export-$(date -u +%Y%m%dT%H%M%SZ)}"
SINCE="${2:-1970-01-01}"
CONTAINER="${HESTIA_POSTGRES_CONTAINER:-hestia-postgres}"
UUID_RE='^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'

if ! [[ "$SINCE" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]]; then
  echo "since must look like 2026-12-01" >&2
  exit 2
fi

# Runs the SQL given on stdin. Variables are passed as -v name=value and referenced as :'name' in
# the SQL; psql quotes them as literals. (psql does not interpolate variables in -c strings, hence
# stdin.)
psql() {
  docker exec -i "$CONTAINER" psql -U postgres -d hestia -v ON_ERROR_STOP=1 -X -q -At "$@"
}

# Reads UUIDs (one per line) from stdin and aborts on anything else.
uuids() {
  local line
  while IFS= read -r line; do
    [ -n "$line" ] || continue
    if ! [[ "$line" =~ $UUID_RE ]]; then
      echo "unexpected query output, not a UUID; aborting" >&2
      exit 3
    fi
    printf '%s\n' "$line"
  done
}

# A file name from the database, made safe for the local file system: no control characters, no
# path separators, no leading dots, at most 200 bytes.
safe_name() {
  printf '%s' "$1" | LC_ALL=C tr -d '\000-\037\177' | LC_ALL=C tr '/\\' '__' | sed 's/^\.*//' \
    | head -c 200
}

umask 077
mkdir -p "$TARGET"

submissions="$(psql -v since="$SINCE" <<'SQL' | uuids
select id from materials.intake_submission
where created_at >= :'since'::date order by created_at
SQL
)"

count=0
while IFS= read -r submission; do
  [ -n "$submission" ] || continue
  folder="$(psql -v id="$submission" <<'SQL'
select to_char(created_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24MISS') || '_' || left(id::text, 8)
from materials.intake_submission where id = :'id'::uuid
SQL
)"
  if ! [[ "$folder" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{6}_[0-9a-f]{8}$ ]]; then
    echo "unexpected folder name for submission $submission; aborting" >&2
    exit 3
  fi
  dir="$TARGET/$folder"
  mkdir -p "$dir"
  psql -v id="$submission" > "$dir/submission.json" <<'SQL'
select json_build_object(
         'id', id, 'org_id', org_id, 'submitter_id', submitter_id, 'course_title', course_title,
         'contact_email', contact_email, 'note', note,
         'terms_version', terms_version, 'terms_sha256', terms_sha256,
         'confirmed_terms', confirmed_terms, 'consent_research', consent_research,
         'consent_replication_package', consent_replication_package, 'created_at', created_at,
         'files', (select coalesce(json_agg(json_build_object(
                     'name', original_name, 'size_bytes', size_bytes, 'sha256', sha256)
                     order by original_name), '[]'::json)
                   from materials.intake_file where submission_id = s.id))
from materials.intake_submission s where id = :'id'::uuid
SQL

  files="$(psql -v id="$submission" <<'SQL' | uuids
select id from materials.intake_file where submission_id = :'id'::uuid order by original_name
SQL
)"
  while IFS= read -r file; do
    [ -n "$file" ] || continue
    # The original name, base64-encoded so that no character in it can end a line or a field.
    name="$(psql -v id="$file" <<'SQL' | base64 -d
select encode(convert_to(original_name, 'UTF8'), 'base64') from materials.intake_file
where id = :'id'::uuid
SQL
)"
    safe="$(safe_name "$name")"
    [ -n "$safe" ] || safe="$file"
    # Two files with the same name: keep both.
    [ ! -e "$dir/$safe" ] || safe="${file:0:8}_$safe"
    psql -v id="$file" <<'SQL' | base64 -d > "$dir/$safe"
select encode(bytes, 'base64') from materials.intake_file where id = :'id'::uuid
SQL
  done <<< "$files"
  count=$((count + 1))
done <<< "$submissions"

echo "Exported $count submission(s) to $TARGET"
