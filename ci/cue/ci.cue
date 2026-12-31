package ci

import (
	"github.com/pyrlyn/ci/pipeline"
	shared "github.com/pyrlyn/ci/steps"
)

// Order: the unit tests and the end-to-end tests on Linux, then, for a version tag, the package.
// There is no linter. A failed job stops the rest.
// A pull request starts CI once, when it is opened or marked ready for review; drafts and later
// pushes start nothing. Comment `/ci` or `run ci` on the pull request to run it for the last commit
// (ci-command.yml). GitHub does not count such a run on the pull request, so `manual-result` copies
// its result to the commit.
workflows: ci: {
	name: "CI"
	on: {
		push: {
			branches: ["main"]
			tags:     ["v*"]
		}
		pull_request: {
			branches: ["main"]
			types:    pipeline.#PullRequestTypes
		}
		workflow_dispatch: null
	}
	permissions: {
		contents: "read"
		packages: "write"
	}

	// A pull request and the manual runs on its branch share a group, so a new run replaces the old one.
	concurrency: pipeline.#Concurrency & {#push: "ref", "cancel-in-progress": "${{ github.event_name != 'push' }}"}
	jobs: {
		workflows: pipeline.#Generated & {#stopRun: true}
		build: {
			if:        pipeline.#NotDraft
			"runs-on": "ubuntu-latest"
			permissions: {
				contents: "read"
				actions:  "write" // stop the run when this job fails
			}
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				uses: pins.setupJavaV4.ref
				with: {
					distribution:   "temurin"
					"java-version": "21"
				}
			}, {
				name: "Unit tests and JAR"
				run:  "./gradlew --no-daemon build"
			}, {
				name: "Upload plugin JAR"
				uses: pins.uploadArtifactV4.ref
				with: {
					name:                "s3-build-cache-jar"
					path:                "build/libs/*.jar"
					"if-no-files-found": "error"
				}
			}, {
				if:   "failure()"
				uses: pipeline.#Uses.stopRun
			}]
		}
		e2e: {
			// Real MinIO and Gradle TestKit.
			if:                pipeline.#NotDraft
			"runs-on":         "ubuntu-latest"
			"timeout-minutes": 30
			permissions: {
				contents: "read"
				actions:  "write" // stop the run when this job fails
			}
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				uses: pins.setupJavaV4.ref
				with: {
					distribution:   "temurin"
					"java-version": "21"
				}
			}, {
				name: "Verify Docker is available"
				run:  "docker info"
			}, {
				name: "E2E tests"
				run:  "./gradlew --no-daemon e2eTest"
			}, {
				name: "Upload e2e reports"
				if:   "failure()"
				uses: pins.uploadArtifactV4.ref
				with: {
					name: "e2e-reports"
					path: "**/build/reports/tests/e2eTest/"
				}
			}, {
				if:   "failure()"
				uses: pipeline.#Uses.stopRun
			}]
		}
		publish: {
			// Version tags only: GitHub Packages refuses a version it already has (409 Conflict), and
			// VERSION_NAME stays the same between releases, so a push to main would always fail here.
			needs:     ["workflows", "build", "e2e"]
			if:        "github.event_name == 'push' && startsWith(github.ref, 'refs/tags/v')"
			"runs-on": "ubuntu-latest"
			permissions: {
				contents: "read"
				packages: "write"
			}
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				uses: pins.setupJavaV4.ref
				with: {
					distribution:   "temurin"
					"java-version": "21"
				}
			}, {
				// Only the GitHub Packages repository: plain `publish` would also try the Maven Central one
				// (added by com.vanniktech.maven.publish), which is handled by publish-central.yml.
				name: "Publish to GitHub Packages"
				env: {
					GITHUB_ACTOR: "${{ github.actor }}"
					GITHUB_TOKEN: "${{ secrets.GITHUB_TOKEN }}"
				}
				run: "./gradlew --no-daemon publishAllPublicationsToGitHubPackagesRepository"
			}]
		}
		"manual-result": pipeline.#ManualResult & {needs: ["workflows", "build", "e2e"]}
	}
}
