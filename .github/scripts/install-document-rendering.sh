#!/usr/bin/env bash
set -Eeuo pipefail

mode="${1:-}"
variant="${2:-writer}"
if [[ $# -gt 2 || ( "$mode" != --only-download && "$mode" != --offline-mode ) ||
      ( "$variant" != writer && "$variant" != writer-draw ) ]]; then
    echo "Usage: $0 {--only-download|--offline-mode} [writer|writer-draw]" >&2
    exit 2
fi
source "$(dirname "$(realpath "${BASH_SOURCE[0]}")")/apt-packages.sh"
# APT owns a private partial/ directory. Keep it outside repository inventories.
packages_dir="$(realpath -m "${TAXONOMY_DOCUMENT_PACKAGES_DIR:-${RUNNER_TEMP:?RUNNER_TEMP or TAXONOMY_DOCUMENT_PACKAGES_DIR must be set}/taxonomy-document-system-packages}")"
packages=(libreoffice-writer poppler-utils)
if [[ "$variant" == writer-draw ]]; then
    packages+=(libreoffice-draw)
fi
trap 'status=$?; echo "::error title=Document rendering packages::Package setup failed (exit $status); document verification has not started." >&2; exit "$status"' ERR

if [[ "$mode" == --only-download ]]; then
    if [[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]; then
        # LibreOffice and Poppler come from Ubuntu. An unrelated runner-image
        # repository must not block their signed metadata refresh. Select the
        # existing source for this invocation without editing global sources.
        ubuntu_sources="${TAXONOMY_UBUNTU_SOURCES:-/etc/apt/sources.list.d/ubuntu.sources}"
        if [[ ! -s "$ubuntu_sources" ]]; then
            echo "Ubuntu package source is missing or empty: $ubuntu_sources" >&2
            exit 1
        fi
        apt_options+=(-o "Dir::Etc::sourcelist=$ubuntu_sources" -o Dir::Etc::sourceparts=-
            -o APT::Get::List-Cleanup=0)
    fi
    prefer_hosted_apt_mirror
    prepare_package_cache "$packages_dir"
    sudo apt-get "${apt_options[@]}" update
    download=(apt-get "${apt_options[@]}" install --download-only -y --no-install-recommends
        -o "Dir::Cache::archives=$packages_dir" "${packages[@]}")
    if [[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]; then
        # A mirror may still send bytes but exhaust the 470s outer deadline.
        # Preserve already verified archives and retry against the official origin.
        sudo timeout --kill-after=5s 210s "${download[@]}" || {
            status=$?
            if [[ "$status" != 124 ]]; then exit "$status"; fi
            mirrors="${TAXONOMY_APT_MIRROR_LIST:-/etc/apt/apt-mirrors.txt}"
            sudo sed -i -E '/^https:\/\/archive\.ubuntu\.com\/ubuntu\/?[[:space:]]/s/priority:[0-9]+/priority:0/; /^https:\/\/mirrors\.kernel\.org\/ubuntu\/?[[:space:]]/s/priority:[0-9]+/priority:10/' "$mirrors"
            sudo "${download[@]}"
        }
    else
        sudo "${download[@]}"
    fi
    write_package_checksums "$packages_dir"
else
    install_cached_packages "$packages_dir" "${packages[@]}"
    soffice --version
    pdftoppm -v
fi
