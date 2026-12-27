package ci

import "github.com/pyrlyn/ci/pipeline"

pipeline.#Project

// Actions that only this repository uses; the common ones are in github.com/pyrlyn/ci/steps.
pins: {
	setupJavaV4:      {repo: "actions/setup-java", sha: "cf277c60eb25467037889841efdb72551f06f6c3", tag: "v4"}
	uploadArtifactV4: {repo: "actions/upload-artifact", sha: "ea165f8d65b6e75b540449e92b4886f43607fa02", tag: "v4"}
}
