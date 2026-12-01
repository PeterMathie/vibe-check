package com.petermathie.vibecheck

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.petermathie.vibecheck.data.DataTransfer
import com.petermathie.vibecheck.data.local.VibeDatabase
import com.petermathie.vibecheck.data.local.WorkoutEntryDraftEntity
import com.petermathie.vibecheck.data.local.WorkoutSetMuscleEntity
import com.petermathie.vibecheck.data.seed.DatabaseSeeder
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ImportValidationTest {
    private lateinit var db: VibeDatabase
    private lateinit var exported: JSONObject
    private var fixtureDirectory: File? = null
    private var fixturePreferenceName: String? = null

    @Before fun setup() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<Context>()
        val runId = InstrumentationRegistry.getArguments().getString("bodyFixtureRunId")
        val context = if (runId == null) application else {
            require(runId.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "Invalid import fixture run ID" }
            val name = "import-fixture-$runId"
            val directory = File(application.cacheDir, name)
            fixtureDirectory = directory
            fixturePreferenceName = name
            val preferences = application.getSharedPreferences(name, 0)
            object : ContextWrapper(application) {
                override fun getFilesDir() = directory
                override fun getSharedPreferences(name: String, mode: Int) = preferences
            }
        }
        db = Room.inMemoryDatabaseBuilder(context, VibeDatabase::class.java).build()
        DatabaseSeeder(context, db).seedIfNeeded()
        exported = JSONObject(DataTransfer.export(db)).getJSONObject("tables")
    }
    @After fun close() {
        db.close()
        fixturePreferenceName?.let {
            assertTrue(ApplicationProvider.getApplicationContext<Context>().deleteSharedPreferences(it))
        }
        fixtureDirectory?.let { assertTrue(!it.exists() || it.deleteRecursively()) }
    }

    private fun fixture(table: String): JSONObject = JSONObject(exported.getJSONArray(table).getJSONObject(0).toString())
    private fun rows(table: String, row: JSONObject): JSONObject = JSONObject().put(table, JSONArray().put(row))
    private fun document(tables: JSONObject): String = JSONObject().put("format", "vibe-trainer").put("version", 1).put("tables", tables).toString()

    @Test fun legacyOmissionsRetainProgrammeAndIndependentDistanceAndFreshRowsDefaultAbsent() = runBlocking {
        val dao = db.editorDao()
        val workout = fixture("workouts").apply { remove("programmeNameSnapshot") }
        val current = dao.workoutById(workout.getString("id"))!!
        dao.workout(current.copy(programmeNameSnapshot = "Recorded programme"))
        val set = fixture("workout_sets").apply {
            remove("distanceValue"); remove("distanceUnit"); remove("musclesSnapshotPresent")
        }
        val saved = dao.setById(set.getString("id"))!!
        dao.set(saved.copy(distanceValue = 18.75, distanceUnit = "cm", musclesSnapshotPresent = true))
        DataTransfer.import(db, document(rows("workouts", workout).put("workout_sets", JSONArray().put(set))))
        assertEquals("Recorded programme", dao.workoutById(current.id)!!.programmeNameSnapshot)
        assertEquals(18.75, dao.setById(saved.id)!!.distanceValue!!, 0.0)
        assertTrue(dao.setById(saved.id)!!.musclesSnapshotPresent)
        val freshWorkout = JSONObject(workout.toString()).put("id", "fresh-legacy")
        val freshSet = JSONObject(set.toString()).put("id", "fresh-legacy-set")
        DataTransfer.import(db, document(rows("workouts", freshWorkout).put("workout_sets", JSONArray().put(freshSet))))
        assertNull(dao.workoutById("fresh-legacy")!!.programmeNameSnapshot)
        assertNull(dao.setById("fresh-legacy-set")!!.distanceValue)
        assertFalse(dao.setById("fresh-legacy-set")!!.musclesSnapshotPresent)
        workout.put("programmeNameSnapshot", JSONObject.NULL)
        set.put("distanceValue", JSONObject.NULL).put("distanceUnit", "")
        DataTransfer.import(db, document(rows("workouts", workout).put("workout_sets", JSONArray().put(set))))
        assertNull(dao.workoutById(current.id)!!.programmeNameSnapshot)
        assertNull(dao.setById(saved.id)!!.distanceValue)
        assertEquals("", dao.setById(saved.id)!!.distanceUnit)
    }

    @Test fun absentMuscleSnapshotsReplaceNewMappingsWhileLegacyOmissionsRetainThem() = runBlocking {
        val dao = db.editorDao()
        val id = fixture("workout_sets").getString("id")
        val original = dao.setById(id)!!.copy(musclesSnapshotPresent = false)
        dao.clearSetMuscles(id)
        dao.set(original)
        val backup = JSONObject(DataTransfer.export(db))
        val sets = backup.getJSONObject("tables").getJSONArray("workout_sets")
        val imported = (0 until sets.length()).map { sets.getJSONObject(it) }.single { it.getString("id") == id }
        val mappings = listOf(WorkoutSetMuscleEntity(id, fixture("muscles").getString("id"), "PRIMARY"))

        for (absent in listOf<Any>(0, false)) {
            dao.set(original.copy(musclesSnapshotPresent = true))
            dao.setMuscles(mappings)
            val legacy = JSONObject(imported.toString()).apply { remove("musclesSnapshotPresent") }
            DataTransfer.import(
                db, document(rows("workout_sets", legacy).put("workout_set_muscles", JSONArray())),
            )
            assertTrue(dao.setById(id)!!.musclesSnapshotPresent)
            assertEquals(mappings, dao.setMuscles(id))

            imported.put("musclesSnapshotPresent", absent)
            DataTransfer.import(db, backup.toString())
            assertFalse(dao.setById(id)!!.musclesSnapshotPresent)
            assertTrue(dao.setMuscles(id).isEmpty())
        }
    }

    @Test fun portableOverridesAndEmptyMappingsStayIndependentAndLegacyImportsDoNotEraseThem() = runBlocking {
        val exercise = fixture("exercises")
        val id = exercise.getString("id")
        val original = db.editorDao().exerciseById(id)
        val override = JSONObject().put("exerciseId", id).put("name", "Local name").put("musclesPresent", true)
        val muscle = fixture("muscles").getString("id")
        val mapping = JSONObject().put("exerciseId", id).put("muscleId", muscle).put("role", "PRIMARY")
        DataTransfer.import(db, document(rows("exercise_overrides", override).put("exercise_muscle_overrides", JSONArray().put(mapping))))
        assertEquals("Local name", db.editorDao().effectiveExerciseById(id)!!.canonicalName)
        assertEquals(original, db.editorDao().exerciseById(id))
        DataTransfer.import(db, document(rows("exercises", exercise)))
        assertEquals(listOf(muscle), db.editorDao().muscleMappings(id).map { it.muscleId })
        DataTransfer.import(db, document(rows("exercise_overrides", override).put("exercise_muscle_overrides", JSONArray())))
        assertTrue(db.editorDao().muscleMappings(id).isEmpty())
        val backup = DataTransfer.export(db)
        DataTransfer.import(db, backup)
        assertTrue(db.editorDao().muscleMappings(id).isEmpty())
        rejected(rows("exercise_overrides", JSONObject(override.toString()).put("name", " ")), "name")
        rejected(rows("exercise_muscle_overrides", JSONObject(mapping.toString()).put("muscleId", "unknown")), "FOREIGN KEY")
        rejected(rows("exercise_overrides", JSONObject(override.toString()).put("unexpected", 1)), "columns")
    }

    @Test fun rawDistanceAndVariantCacheRoundTripWithOmissionRetentionAndWrongOwnerRollback() = runBlocking {
        val variants = db.editorDao().variations().first()
        val exerciseRows = exported.getJSONArray("workout_exercises")
        val row = (0 until exerciseRows.length()).map { exerciseRows.getJSONObject(it) }.first { candidate ->
            variants.any { it.exerciseId == candidate.getString("actualExerciseId") }
        }
        val variant = variants.first { it.exerciseId == row.getString("actualExerciseId") }
        val draft = com.petermathie.vibecheck.ui.emptyEntryDraft(row.getString("id"), 4).copy(
            setId = "raw-distance", romValue = "42.125", romUnit = "cm", distanceValue = "18.7500",
            variationId = variant.id, rpe = ".",
        )
        val cached = com.petermathie.vibecheck.ui.encodeVariantDraft(
            draft, "measurementMetric=DISTANCE;reps=false", variant.name, variant.trackingType, variant.progressionRank,
        )
        val key = com.petermathie.vibecheck.ui.variantDraftKey(draft.setId, draft.variationId)
        val cache = JSONObject().put(key, cached).toString()
        db.editorDao().entryDraft(draft.copy(variantDraftCache = cache))
        val export = JSONObject(DataTransfer.export(db)).getJSONObject("tables").getJSONArray("workout_entry_drafts")
        val legacy = export.getJSONObject(0).apply {
            remove("distanceValue"); remove("distanceUnit"); remove("variantDraftCache")
        }
        DataTransfer.import(db, document(rows("workout_entry_drafts", legacy)))
        assertEquals(draft.copy(variantDraftCache = cache), db.editorDao().entryDrafts(draft.workoutExerciseId).single())
        val backup = DataTransfer.export(db)
        db.editorDao().deleteEntryDrafts(draft.workoutExerciseId)
        DataTransfer.import(db, backup)
        assertEquals(draft.copy(variantDraftCache = cache), db.editorDao().entryDrafts(draft.workoutExerciseId).single())
        val portable = JSONObject(DataTransfer.export(db)).getJSONObject("tables")
            .getJSONArray("workout_entry_drafts").getJSONObject(0)
        listOf<Any>(cached, JSONObject(cached)).forEach { representation ->
            val encodedCache = JSONObject().put(key, representation).toString()
            val imported = JSONObject(portable.toString()).put("variantDraftCache", encodedCache)
            DataTransfer.import(db, document(rows("workout_entry_drafts", imported)))
            val loaded = db.editorDao().entryDrafts(draft.workoutExerciseId).single()
            val decoded = com.petermathie.vibecheck.ui.decodeVariantDraftCache(loaded.variantDraftCache)
            val restored = com.petermathie.vibecheck.ui.restoreVariantDraft(
                loaded.copy(romValue = "", romUnit = "degrees", distanceValue = "", distanceUnit = ""),
                decoded.getValue(key),
            )
            assertEquals(draft.setId, restored.setId)
            assertEquals(draft.variationId, restored.variationId)
            assertEquals("42.125", restored.romValue)
            assertEquals("cm", restored.romUnit)
            assertEquals("18.7500", restored.distanceValue)
            assertEquals("cm", restored.distanceUnit)
            assertEquals(loaded, restored)
        }
        val malformed = JSONObject(legacy.toString()).put("variantDraftCache", JSONObject().put("[\"other-set\",null]", cached).toString())
        rejected(rows("workout_entry_drafts", malformed), "identity")
        rejected(rows("workout_sets", fixture("workout_sets").put("distanceValue", -1).put("distanceUnit", "cm")), "negative")
        rejected(rows("workout_sets", fixture("workout_sets").put("distanceValue", 3).put("distanceUnit", "degrees")), "unit")
    }

    @Test
    fun programmeColoursRoundTripAndLegacyImportsKeepExistingChoices() = runBlocking {
        val legacy = fixture("programmes").apply { remove("colourArgb") }
        val id = legacy.getString("id")
        val dao = db.editorDao()
        val programme = dao.programmes().first().first { it.id == id }
        dao.programme(programme.copy(colourArgb = 0xFFFFA726L))
        val history = dao.workouts().first()
        DataTransfer.import(db, document(rows("programmes", legacy)))
        assertEquals(0xFFFFA726L, dao.programmes().first().first { it.id == id }.colourArgb)
        val newLegacy = JSONObject(legacy.toString()).put("id", "new-legacy-plan").put("isDemo", 0)
        DataTransfer.import(db, document(rows("programmes", newLegacy)))
        val assigned = dao.programmes().first().first { it.id == "new-legacy-plan" }.colourArgb
        assertEquals(com.petermathie.vibecheck.domain.model.programmeColour("new-legacy-plan"), assigned)
        val backup = DataTransfer.export(db)
        DataTransfer.import(db, backup)
        DataTransfer.import(db, document(rows("programmes", newLegacy)))
        assertEquals(assigned, dao.programmes().first().first { it.id == "new-legacy-plan" }.colourArgb)
        assertEquals(0xFFFFA726L, dao.programmes().first().first { it.id == id }.colourArgb)
        assertEquals(history, dao.workouts().first())
    }

    @Test
    fun invalidProgrammeColoursRollBack() = runBlocking {
        listOf(-1L, 0x1FFFFFFFFL).forEach {
            rejected(rows("programmes", fixture("programmes").put("colourArgb", it)), "colourArgb")
        }
    }

    @Test
    fun legacyBodyweightsDefaultToActiveAndClearedRowsRoundTripWithNotes() = runBlocking {
        val legacy = JSONObject()
            .put("id", "legacy-bodyweight").put("recordedAt", 123)
            .put("metric", "Bodyweight").put("value", 176.369809744)
            .put("unit", "lb").put("notes", "Legacy note").put("isDemo", 0)
        DataTransfer.import(db, document(rows("body_measurements", legacy)))
        val original = db.editorDao().measurements().first().single { it.id == "legacy-bodyweight" }
        assertFalse(original.isWeightCleared)
        db.editorDao().measurement(original.copy(isWeightCleared = true))
        val backup = DataTransfer.export(db)
        DataTransfer.import(db, backup)
        assertFalse(db.editorDao().measurements().first().any { it.id == original.id })
        val retained = db.editorDao().bodyweightsForDay(0, 1000).single { it.id == original.id }
        assertEquals(original.copy(isWeightCleared = true), retained)
    }

    @Test
    fun invalidBodyweightClearFlagsRollBackRatherThanCoerceOrHideOtherMetrics() = runBlocking {
        val row = JSONObject()
            .put("id", "invalid-bodyweight").put("recordedAt", 123)
            .put("metric", "Bodyweight").put("value", 80.0)
            .put("unit", "kg").put("notes", "Keep").put("isDemo", 0)
            .put("isWeightCleared", 2)
        rejected(rows("body_measurements", row), "isWeightCleared")
        row.put("isWeightCleared", true).put("metric", "Waist")
        rejected(rows("body_measurements", row), "Only bodyweight")
    }

    @Test
    fun vibeTrainerBackupIdentityRemainsImportCompatible() = runBlocking {
        val legacyBackup = JSONObject()
            .put("format", "vibe-trainer")
            .put("version", 1)
            .put("tables", JSONObject())
            .toString()

        DataTransfer.import(db, legacyBackup)

        assertEquals("vibe-trainer", JSONObject(DataTransfer.export(db)).getString("format"))
    }

    @Test
    fun legacyHabitRowsDefaultToRelativeAndNewPrimaryAndModeRoundTrip() = runBlocking {
        val tracker = fixture("trackers").apply {
            remove("heatmapFieldId")
            remove("heatmapMode")
        }
        DataTransfer.import(db, document(rows("trackers", tracker)))
        val id = tracker.getString("id")
        val legacy = db.editorDao().trackers().first().first { it.id == id }
        assertNull(legacy.heatmapFieldId)
        assertEquals("RELATIVE", legacy.heatmapMode)
        val primary = db.editorDao().fields().first().first { it.trackerId == id && !it.isArchived }
        db.editorDao().tracker(legacy.copy(heatmapFieldId = primary.id, heatmapMode = "GOAL"))
        val backup = DataTransfer.export(db)
        DataTransfer.import(db, backup)
        assertEquals(primary.id, db.editorDao().trackers().first().first { it.id == id }.heatmapFieldId)
        assertEquals("GOAL", db.editorDao().trackers().first().first { it.id == id }.heatmapMode)
    }

    @Test
    fun invalidHabitModeAndCrossHabitPrimaryRollBack() = runBlocking {
        rejected(rows("trackers", fixture("trackers").put("heatmapMode", "UNKNOWN")), "heatmapMode")
        rejected(rows("trackers", fixture("trackers").put("heatmapFieldId", "missing-field")), "heatmap")
    }

    @Test
    fun customBandsAndExclusiveMetricSettingsRoundTripWhileBuiltInBandsStayProtected() = runBlocking {
        val band = fixture("bands").put("id", "custom-band").put("name", "Custom blue")
            .put("colourArgb", 0xFF5085D6L).put("widthCentimetres", 4.0)
        val exercise = fixture("exercises").put(
            "inputConfig",
            "resistanceMetric=BANDS;measurementMetric=RANGE_OF_MOTION;reps=false",
        )
        DataTransfer.import(db, document(rows("bands", band).put("exercises", JSONArray().put(exercise))))
        val backup = DataTransfer.export(db)
        DataTransfer.import(db, backup)
        assertEquals("Custom blue", db.editorDao().bandById("custom-band")!!.name)
        assertEquals(exercise.getString("inputConfig"), db.editorDao().exerciseById(exercise.getString("id"))!!.inputConfig)
        rejected(rows("bands", fixture("bands").put("name", "Changed built-in")), "seeded")
        rejected(rows("exercises", fixture("exercises").put("inputConfig", "measurementMetric=UNKNOWN")), "Unknown")
        listOf("widthCentimetres" to 0, "colourArgb" to -1, "name" to " ").forEach { (key, value) ->
            rejected(rows("bands", fixture("bands").put("id", "invalid-custom").put(key, value)),
                when (key) { "widthCentimetres" -> "positive"; "colourArgb" -> "colourArgb"; else -> "name" })
        }
        val more = JSONArray().apply {
            (2..4).forEach { put(JSONObject(band.toString()).put("id", "custom-band-$it")) }
        }
        DataTransfer.import(db, document(JSONObject().put("bands", more)))
        assertEquals(8, db.editorDao().bandCount())
        rejected(rows("bands", JSONObject(band.toString()).put("id", "ninth-band")), "eight")
    }

    @Test
    fun legacyTimingRowsAndMutableMeasurementConfigurationRemainPortable() = runBlocking {
        val set = fixture("workout_sets").put("holdMillis", 1234)
        set.remove("tutEntriesMillis")
        val exercise = fixture("exercises")
        val newConfig = exercise.getString("inputConfig") + ";manyTuts=true"
        exercise.put("inputConfig", newConfig)
        DataTransfer.import(db, document(rows("exercises", exercise).put("workout_sets", JSONArray().put(set))))
        assertEquals(newConfig, db.editorDao().exerciseById(exercise.getString("id"))!!.inputConfig)
        db.openHelper.readableDatabase.query("SELECT holdMillis,tutEntriesMillis FROM workout_sets WHERE id=?", arrayOf(set.getString("id"))).use {
            assertTrue(it.moveToFirst())
            assertEquals(1234L, it.getLong(0))
            assertEquals("[]", it.getString(1))
        }
    }

    @Test
    fun timingOverflowAndMismatchedTotalsRollBack() = runBlocking {
        rejected(rows("workout_sets", fixture("workout_sets").put("tutEntriesMillis", "[1000,2000]").put("holdMillis", 1000)), "total")
        rejected(rows("workout_sets", fixture("workout_sets").put("tutEntriesMillis", List(9) { 1000 }.joinToString(",", "[", "]"))), "eight")
        rejected(rows("workout_sets", fixture("workout_sets").put("tutEntriesMillis", "[-1]")), "range")
    }

    @Test
    fun measurementOrderAndHistoricalSnapshotRoundTripWithoutSchemaChanges() = runBlocking {
        val order = ";measurementOrder=rpe,totalTime,tut,reps,weight"
        val exercise = fixture("exercises").apply { put("inputConfig", getString("inputConfig") + order) }
        val set = fixture("workout_sets").put("variationInputConfigSnapshot", "reps=true$order")
        DataTransfer.import(db, document(rows("exercises", exercise).put("workout_sets", JSONArray().put(set))))
        val backup = DataTransfer.export(db)
        DataTransfer.import(db, backup)
        assertEquals(exercise.getString("inputConfig"), db.editorDao().exerciseById(exercise.getString("id"))!!.inputConfig)
        db.openHelper.readableDatabase.query(
            "SELECT variationInputConfigSnapshot FROM workout_sets WHERE id=?", arrayOf(set.getString("id")),
        ).use {
            assertTrue(it.moveToFirst())
            assertEquals(set.getString("variationInputConfigSnapshot"), it.getString(0))
        }
    }

    @Test
    fun malformedMeasurementOrdersRollBackAllChanges() = runBlocking {
        rejected(rows("exercises", fixture("exercises").put("inputConfig", "measurementOrder=reps,reps")), "Duplicate measurement")
        rejected(rows("exercise_variations", fixture("exercise_variations").put("inputConfig", "measurementOrder=unknown")), "Unknown measurement")
        rejected(rows("workout_sets", fixture("workout_sets").put("variationInputConfigSnapshot", "measurementOrder=reps;measurementOrder=rpe")), "Duplicate measurement")
    }

    @Test
    fun unfinishedEntryDraftRoundTripsThroughBackup() = runBlocking {
        val workoutExerciseId = fixture("workout_exercises").getString("id")
        val draft = WorkoutEntryDraftEntity(
            workoutExerciseId = workoutExerciseId,
            setId = "backup-draft-set",
            ordinal = 3,
            performance = "12",
            rpe = "8",
            detailsOpen = true,
            warmUp = false,
            failed = false,
            bandIds = "band-yellow",
            variationId = null,
            leftValue = "",
            rightValue = "",
            addedWeight = "10",
            assistance = "",
            romValue = "",
            romUnit = "",
            updatedAt = 123456L,
            timeHeld = "15",
            timeUnderTension = "9",
        )
        db.editorDao().entryDraft(draft)
        val backup = DataTransfer.export(db)
        db.editorDao().deleteEntryDrafts(workoutExerciseId)

        DataTransfer.import(db, backup)

        assertEquals(draft, db.editorDao().entryDraft(workoutExerciseId))
    }

    /** A valid insert comes first, proving later validation errors undo earlier writes. */
    private suspend fun rejected(tables: JSONObject, expected: String) {
        val before = DataTransfer.export(db)
        val exercises = JSONArray().put(fixture("exercises").put("id", "import-rollback-marker").put("isCustom", 1))
        tables.optJSONArray("exercises")?.let { old -> repeat(old.length()) { exercises.put(old.get(it)) } }
        tables.put("exercises", exercises)
        val failure = try { DataTransfer.import(db, document(tables)); null } catch (e: Exception) { e }
        assertNotNull("Import should reject $expected", failure)
        assertTrue("Wrong error: ${failure?.message}", failure?.message?.contains(expected, ignoreCase = true) == true)
        assertEquals("Rejected import must roll back every table", before, DataTransfer.export(db))
    }

    @Test(timeout=120000) fun invalidSetValuesRollBack() = runBlocking {
        rejected(rows("workout_sets", fixture("workout_sets").put("setType", "TYPO")), "setType")
        rejected(rows("workout_sets", fixture("workout_sets").put("reps", -1)), "reps")
        rejected(rows("workout_sets", fixture("workout_sets").put("reps", 1_000_000_001.0)), "range")
        rejected(rows("workout_sets", fixture("workout_sets").put("weightKg", "NaN")), "finite")
        rejected(rows("workout_sets", fixture("workout_sets").put("rpe", 11)), "rpe")
        rejected(rows("workout_sets", fixture("workout_sets").put("result", "FAILED").put("reps", 5)), "zero")
    }

    @Test(timeout=120000) fun malformedTablesAndDuplicateKeysAreRejected() = runBlocking {
        rejected(JSONObject().put("workout_sets", "not-an-array"), "array")
        val row = fixture("programmes").put("id", "duplicate-programme")
        rejected(JSONObject().put("programmes", JSONArray().put(row).put(row)), "Duplicate")
        rejected(rows("programmes", fixture("programmes").put("isDemo", 3)), "0/1")
        rejected(rows("workouts", fixture("workouts").put("finishedAt", JSONObject.NULL)), "finishedAt")
    }

    @Test(timeout=120000) fun seededDefinitionsCannotBeChangedOrAdded() = runBlocking {
        rejected(rows("exercises", fixture("exercises").put("canonicalName", "Modified seed")), "seeded")
        rejected(rows("exercises", fixture("exercises").put("isCustom", 1)), "seeded")
        rejected(rows("exercises", fixture("exercises").put("id", "new-seeded-exercise")), "seeded")
        rejected(rows("bands", fixture("bands").put("widthCentimetres", 99)), "seeded")
        rejected(rows("exercise_variations", fixture("exercise_variations").put("progressionRank", 99)), "seeded")
        rejected(rows("exercise_aliases", fixture("exercise_aliases").put("alias", "Modified alias")), "seeded")
        val mapping=fixture("exercise_muscles")
        rejected(rows("exercise_muscles", mapping.put("role", if(mapping.getString("role")=="PRIMARY") "SECONDARY" else "PRIMARY")), "seeded")
    }

    @Test(timeout=120000) fun crossExerciseVariationsAndUnknownBandsRollBack() = runBlocking {
        val set = fixture("workout_sets")
        rejected(rows("workout_sets", JSONObject(set.toString()).put("variationId", "missing-variation")), "variation")
        val allRows=exported.getJSONArray("workout_exercises")
        val actual=(0 until allRows.length()).map { allRows.getJSONObject(it) }.first { it.getString("id")==set.getString("workoutExerciseId") }.getString("actualExerciseId")
        val other=if(actual=="core:bench-press") "core:pull-up" else "core:bench-press"
        val variation=JSONObject().put("id","wrong-owner").put("exerciseId",other).put("name","Other exercise variation").put("progressionRank",99).put("isSeeded",0)
        rejected(rows("exercise_variations",variation).put("workout_sets",JSONArray().put(JSONObject(set.toString()).put("variationId","wrong-owner"))), "variation")
        rejected(rows("workout_set_bands",JSONObject().put("setId",set.getString("id")).put("bandId","missing-band").put("ordinal",0)), "FOREIGN KEY")
        rejected(rows("workout_muscles",fixture("workout_muscles").put("muscleId","missing-muscle")), "Unknown muscle")
    }

    @Test(timeout=120000) fun incompatibleHabitDataAndTargetsRollBack() = runBlocking {
        rejected(rows("tracker_daily_values",fixture("tracker_daily_values").put("numericValue",JSONObject.NULL).put("textValue","minutes")), "Habit value")
        rejected(rows("tracker_fields",fixture("tracker_fields").put("targetComparison","AT_LEAST").put("targetValue",JSONObject.NULL)), "together")
        rejected(rows("tracker_fields",fixture("tracker_fields").put("valueType","BOOLEAN").put("targetComparison","AT_LEAST").put("targetValue",1)), "numerical")
        rejected(rows("tracker_fields",fixture("tracker_fields").put("targetComparison","RANGE").put("targetValue",10).put("targetMaxValue",5)), "maximum")
        rejected(rows("tracker_daily_values",fixture("tracker_daily_values").put("epochDay",Long.MAX_VALUE)), "calendar range")
        val choiceField=fixture("tracker_fields").put("id","choice-field").put("valueType","CHOICE").put("unit",JSONObject.NULL)
            .put("targetComparison",JSONObject.NULL).put("targetValue",JSONObject.NULL).put("targetMaxValue",JSONObject.NULL).put("choiceOptions","Good\nBad")
        choiceField.remove("choiceOptionsJson")
        val choiceValue=fixture("tracker_daily_values").put("fieldId","choice-field").put("numericValue",JSONObject.NULL).put("booleanValue",JSONObject.NULL).put("textValue","Unknown")
            .put("choiceOptionId","choice-field:bad").put("choiceIntensity","INVALID")
        rejected(rows("tracker_fields",choiceField).put("tracker_daily_values",JSONArray().put(choiceValue)), "choiceIntensity")
    }

    @Test(timeout=120000) fun failedZeroAndBooleanInputAreAccepted() = runBlocking {
        val set=fixture("workout_sets").put("result","FAILED").put("reps",0).put("holdMillis",0)
            .put("leftReps",JSONObject.NULL).put("rightReps",JSONObject.NULL).put("leftHoldMillis",JSONObject.NULL).put("rightHoldMillis",JSONObject.NULL).put("romValue",JSONObject.NULL)
        val exercise=fixture("exercises").put("id","valid-custom").put("isCustom",true).put("isArchived",false)
        DataTransfer.import(db,document(rows("exercises",exercise).put("workout_sets",JSONArray().put(set))))
        val after=JSONObject(DataTransfer.export(db)).getJSONObject("tables").getJSONArray("exercises")
        assertTrue((0 until after.length()).any { after.getJSONObject(it).getString("id")=="valid-custom" })
    }

    @Test(timeout=120000) fun legacyChoiceBackupGainsStableIndependentSnapshots() = runBlocking {
        val trackerId = fixture("trackers").getString("id")
        val field = fixture("tracker_fields")
            .put("id", "legacy-choice")
            .put("trackerId", trackerId)
            .put("name", "Legacy mood")
            .put("valueType", "CHOICE")
            .put("unit", JSONObject.NULL)
            .put("targetComparison", JSONObject.NULL)
            .put("targetValue", JSONObject.NULL)
            .put("targetMaxValue", JSONObject.NULL)
            .put("choiceOptions", "Low\nOkay\nHigh")
            .put("choiceLightThrough", 0)
            .put("choiceDarkFrom", 2)
        field.remove("choiceOptionsJson")
        val value = fixture("tracker_daily_values")
            .put("fieldId", "legacy-choice")
            .put("numericValue", JSONObject.NULL)
            .put("booleanValue", JSONObject.NULL)
            .put("textValue", "Okay")
        value.remove("choiceOptionId")
        value.remove("choiceIntensity")

        DataTransfer.import(
            db,
            document(
                JSONObject()
                    .put("tracker_fields", JSONArray().put(field))
                    .put("tracker_daily_values", JSONArray().put(value)),
            ),
        )

        val exportedTables = JSONObject(DataTransfer.export(db)).getJSONObject("tables")
        val exportedField = (0 until exportedTables.getJSONArray("tracker_fields").length())
            .map { exportedTables.getJSONArray("tracker_fields").getJSONObject(it) }
            .single { it.getString("id") == "legacy-choice" }
        val exportedValue = (0 until exportedTables.getJSONArray("tracker_daily_values").length())
            .map { exportedTables.getJSONArray("tracker_daily_values").getJSONObject(it) }
            .single { it.getString("fieldId") == "legacy-choice" }
        assertTrue(exportedField.getString("choiceOptionsJson").contains("\"id\":\"legacy-choice:choice:1\""))
        assertEquals("legacy-choice:choice:1", exportedValue.getString("choiceOptionId"))
        assertEquals("MEDIUM", exportedValue.getString("choiceIntensity"))
    }

    @Test(timeout=120000) fun multipleActiveDraftsRollBack() = runBlocking {
        val first=fixture("workouts").put("id","draft-one").put("status","DRAFT").put("finishedAt",JSONObject.NULL)
        val second=JSONObject(first.toString()).put("id","draft-two")
        rejected(JSONObject().put("workouts",JSONArray().put(first).put(second)), "one active draft")
    }

    @Test(timeout=120000) fun publishedExampleImportsIdempotentlyWithStackedBands() = runBlocking {
        val example=InstrumentationRegistry.getInstrumentation().context.assets.open("historical-workout.json").bufferedReader().use { it.readText() }
        DataTransfer.import(db,example)
        val once=DataTransfer.export(db)
        DataTransfer.import(db,example)
        assertEquals(once,DataTransfer.export(db))
        val tables=JSONObject(once).getJSONObject("tables")
        val links=tables.getJSONArray("workout_set_bands")
        assertEquals(3,(0 until links.length()).count { links.getJSONObject(it).getString("setId")=="example-set" })
    }
}
