package com.m8trx.twin.history

import java.nio.file.Files
import java.nio.file.Path

/**
 * Which departments a store actually carries ON ITS FLOOR — the departments the live sales stream may draw demand from.
 *
 * A department is floor-carried when at least [MIN_SHARE] (50 %) of its EANs have a `kind=floor` row with `qty > 0` in the
 * store's `model/stock-plan.csv` (`ean,zone_code,zone_id,qty,kind`). Six stores lump cycling goods and road bikes into a big
 * `general` department that the plan hardly puts on the floor, so a sampler weighted by SKU count wants lines nobody can sell.
 * A store without a stock plan keeps every department (no change).
 */
object FloorCarried {
    const val MIN_SHARE = 0.5

    /** Pure rule: [deptByEan] = every EAN's department, [floorEans] = EANs with a floor row of qty > 0. */
    fun departments(deptByEan: Map<String, String>, floorEans: Set<String>): Set<String> =
        deptByEan.entries.groupBy({ it.value }, { it.key }).filter { (_, eans) -> eans.count { it in floorEans } >= MIN_SHARE * eans.size }.keys

    fun departments(slug: String, chainDir: Path): Set<String> {
        val dir = chainDir.resolve("stores/$slug")
        val assortment = dir.resolve("assortment.csv")
        val dept = if (Files.exists(assortment)) readAssortment(assortment) else emptyMap()
        val plan = dir.resolve("model/stock-plan.csv")
        if (!Files.exists(plan)) return dept.values.toSet()
        val lines = Files.readAllLines(plan)
        val h = lines.firstOrNull()?.split(",").orEmpty()
        val iEan = h.indexOf("ean")
        val iQty = h.indexOf("qty")
        val iKind = h.indexOf("kind")
        if (iEan < 0 || iQty < 0 || iKind < 0) return dept.values.toSet()
        val floor = lines.drop(1).mapNotNullTo(HashSet()) { l ->
            val c = l.split(",")
            val ean = c.getOrNull(iEan)?.trim().orEmpty()
            if (ean.isNotEmpty() && c.getOrNull(iKind)?.trim() == "floor" && (c.getOrNull(iQty)?.trim()?.toDoubleOrNull() ?: 0.0) > 0.0) ean else null
        }
        return departments(dept, floor)
    }

    /** Every department the store's assortment holds. */
    fun allDepartments(slug: String, chainDir: Path): Set<String> =
        chainDir.resolve("stores/$slug/assortment.csv").let { if (Files.exists(it)) readAssortment(it).values.toSet() else emptySet() }

    private fun readAssortment(file: Path): Map<String, String> {
        val lines = Files.readAllLines(file)
        val h = com.m8trx.twin.connect.csvSplit(lines.first())
        val iEan = h.indexOf("ean")
        val iDept = h.indexOf("department")
        require(iEan >= 0 && iDept >= 0) { "$file lacks ean/department" }
        return lines.drop(1).mapNotNull { l ->
            val c = com.m8trx.twin.connect.csvSplit(l)
            val e = c.getOrNull(iEan)?.trim().orEmpty()
            if (e.isEmpty()) null else e to c.getOrNull(iDept)?.trim().orEmpty()
        }.toMap()
    }
}
