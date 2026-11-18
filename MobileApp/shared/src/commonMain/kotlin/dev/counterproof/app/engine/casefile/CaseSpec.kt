package dev.counterproof.app.engine.casefile

/**
 * Everything needed to compile a case: its manifest and the Kite sources of the contract and of each lane, in manifest
 * lane order. Built by the corpus installer from `case.json`, `contract.kite` and `lane_<n>.kite`, by the importer
 * from a portable case, and by the Forge.
 */
data class CaseSpec(val manifest: CaseManifest, val contractSource: String, val laneSources: List<String>) {
    val id: String get() = manifest.id

    companion object {
        const val CONTRACT_FILE = "contract.kite"

        /** Builds a spec from a `case.json` text and a reader of the case folder's files (by file name). */
        fun fromFiles(caseJson: String, readFile: (String) -> String): CaseSpec {
            val manifest = CaseJson.decodeManifest(caseJson)
            return CaseSpec(manifest, readFile(CONTRACT_FILE), manifest.lanes.map { readFile(it.file) })
        }
    }
}
