package dev.shugyo.data

/**
 * Built-in nursing drills that need no scanning: drug-name endings, antidotes, high-alert meds and drug
 * levels, lab values and vital signs, and priority / delegation / safety rules. Each is a set of key terms
 * (front → back) grouped into sections, played in Cram (flip, multiple choice, write). Values are the ones
 * commonly taught in nursing programs; labs and programs differ a little, so each set says to follow theirs.
 */
object NursingRef {
    class Drill(val id: String, val title: String, val emoji: String, val blurb: String, val front: String, val back: String)

    val drills = listOf(
        Drill("ref:stems", "Drug name endings", "💊", "-olol, -pril, -sartan… know the class from the name", "Ending", "Class and what to watch"),
        Drill("ref:antidotes", "Antidotes", "🛟", "What reverses what", "Drug or poison", "Antidote"),
        Drill("ref:highalert", "High-alert meds & drug levels", "⚠️", "The meds that hurt most when wrong, and their safe levels", "Drug", "Why it's high-alert / its level"),
        Drill("ref:labs", "Lab values & vital signs", "🧪", "Normal ranges and what highs and lows look like", "Lab", "Normal range"),
        Drill("ref:priority", "Priority, delegation & safety", "🚦", "Who to see first, what to delegate, isolation", "Rule", "What it means"),
    )

    fun isRef(id: String) = id.startsWith("ref:")

    private class E(val front: String, val back: String, val trick: String = "", val example: String = "")

    private fun build(id: String, sections: List<Pair<String, List<E>>>): Deck {
        val d = drills.first { it.id == id }
        val objectives = ArrayList<Objective>()
        val terms = ArrayList<Term>()
        sections.forEachIndexed { si, (name, list) ->
            val oid = "${id.removePrefix("ref:")}_$si"
            val ids = list.indices.map { "${oid}_$it" }
            objectives.add(Objective(oid, name, name, "", ids, section = name))
            list.forEachIndexed { i, e -> terms.add(Term(ids[i], e.front, e.back, "", e.trick, e.example, oid)) }
        }
        return Deck(
            id = id, title = d.title, subject = "Nursing reference", source = "", created = 0L,
            overview = d.blurb, sections = emptyList(), objectives = objectives, terms = terms,
            tables = emptyList(), figures = emptyList(), questions = emptyList(),
        )
    }

    private val cache = HashMap<String, Deck>()

    fun deck(id: String): Deck? {
        if (!isRef(id)) return null
        synchronized(cache) { cache[id]?.let { return it } }
        val sections = when (id) {
            "ref:stems" -> stems
            "ref:antidotes" -> antidotes
            "ref:highalert" -> highAlert
            "ref:labs" -> labs
            "ref:priority" -> priority
            else -> return null
        }
        val d = build(id, sections)
        synchronized(cache) { cache[id] = d }
        return d
    }

    // ================================================================ drug name endings

    private val stems = listOf(
        "Heart & blood pressure" to listOf(
            E("-olol", "Beta blockers: slow the heart rate and lower BP. Check the apical pulse and BP first; hold for a low HR or BP per the order. Can hide the signs of low blood sugar.", "\"-olol\": the heart goes slow-slow.", "metoprolol, atenolol, propranolol"),
            E("-pril", "ACE inhibitors: lower BP, protect the heart and kidneys. Watch for a dry cough, high potassium, and angioedema (swelling of the face/tongue: an emergency).", "\"-pril\": a cough in April.", "lisinopril, enalapril, captopril"),
            E("-sartan", "ARBs: like ACE inhibitors (lower BP) but without the cough. Watch potassium. Avoid in pregnancy (ACE inhibitors too).", "\"Sartan\" is the ACE inhibitor's cousin.", "losartan, valsartan"),
            E("-dipine", "Calcium channel blockers (dihydropyridines): relax arteries and lower BP. Side effects: headache, flushing, ankle swelling. Avoid grapefruit juice.", "\"Dip\" the BP.", "amlodipine, nifedipine"),
            E("-statin", "Statins: lower LDL cholesterol. Report unexplained muscle pain (rhabdomyolysis); check liver enzymes; avoid grapefruit juice with some.", "\"Stat\"-in: cholesterol down stat.", "atorvastatin, simvastatin, rosuvastatin"),
            E("-azosin", "Alpha-1 blockers: lower BP and ease BPH urine flow. First dose can drop BP on standing: give at bedtime, rise slowly.", "\"-zosin\": doze off (take it at bedtime).", "prazosin, doxazosin, terazosin (tamsulosin is similar)"),
        ),
        "Blood thinners" to listOf(
            E("-parin", "Heparins (anticoagulants): watch for bleeding; heparin is monitored by aPTT; watch platelets for HIT. Antidote: protamine sulfate. Don't rub subcut sites.", "Heparin, enoxaparin: \"-parin\" prevents clots.", "heparin, enoxaparin"),
            E("-xaban", "Factor Xa inhibitors (anticoagulants): bleeding risk; no routine lab monitoring. Antidote: andexanet alfa.", "\"Xa\" is in the name: factor Xa.", "rivaroxaban, apixaban"),
            E("-gatran", "Direct thrombin inhibitor (anticoagulant): bleeding risk; swallow capsules whole. Antidote: idarucizumab.", "\"Gate\" the thrombin.", "dabigatran"),
            E("-ase", "Thrombolytics (\"clot busters\"): dissolve clots in stroke, MI or PE. Serious bleeding risk; strict time windows and bleeding checks.", "Enzymes end in -ase.", "alteplase, tenecteplase"),
        ),
        "Diuretics" to listOf(
            E("-semide / -etanide", "Loop diuretics: strong, fast fluid loss. Watch for low potassium, low BP and dehydration; rapid IV can harm hearing. Daily weights, I&O.", "Loops lose a lot (and lose K).", "furosemide, bumetanide, torsemide"),
            E("-thiazide", "Thiazide diuretics: lower BP. Watch for low potassium and sodium; can raise glucose, uric acid (gout) and calcium.", "\"Thigh\"-azide: mild, steady.", "hydrochlorothiazide, chlorthalidone (similar)"),
            E("-actone", "Potassium-sparing diuretic: watch for HIGH potassium; no potassium supplements or salt substitutes.", "Spironolactone spares (keeps) K.", "spironolactone"),
        ),
        "Infections" to listOf(
            E("-cillin", "Penicillins: ask about allergies first (anaphylaxis). Diarrhea is common. Some cross-allergy with cephalosporins.", "\"-cillin\" kills (bacteria).", "amoxicillin, ampicillin, piperacillin"),
            E("cef- / ceph-", "Cephalosporins: check for a penicillin allergy; C. diff diarrhea risk.", "The \"chef\" of antibiotics.", "cefazolin, ceftriaxone, cephalexin"),
            E("-cycline", "Tetracyclines: sun sensitivity; don't take with milk, antacids or iron; not in pregnancy or children under 8 (stains teeth).", "\"Cycle\" in the sun = burn.", "doxycycline, tetracycline"),
            E("-floxacin", "Fluoroquinolones: tendon rupture (black box), sun sensitivity, QT prolongation; separate from antacids, iron, calcium.", "\"Flox\": tendons snap.", "ciprofloxacin, levofloxacin"),
            E("-mycin / -micin", "Either aminoglycosides (gentamicin, tobramycin: toxic to ears and kidneys, check peak/trough and creatinine) or macrolides (azithromycin, erythromycin: GI upset, QT prolongation).", "For -mycin, learn which family the drug is in.", "gentamicin, tobramycin, azithromycin"),
            E("-azole", "Azole antifungals: liver toxicity and many drug interactions. (Metronidazole also ends this way: no alcohol with it.)", "\"Azole\" for fungus.", "fluconazole, ketoconazole"),
            E("-vir", "Antivirals: acyclovir needs good hydration (kidneys); oseltamivir works best within 48 hours of flu symptoms.", "\"Vir\" for virus.", "acyclovir, valacyclovir, oseltamivir"),
        ),
        "Stomach & nausea" to listOf(
            E("-prazole", "Proton pump inhibitors: cut stomach acid. Take 30–60 min before breakfast. Long-term: C. diff, low magnesium, bone loss.", "\"Praise\" the stomach: acid down.", "omeprazole, pantoprazole"),
            E("-tidine", "H2 blockers: cut stomach acid. Cimetidine has many drug interactions.", "\"Tidy\" up the acid.", "famotidine, cimetidine"),
            E("-setron", "5-HT3 antagonists (antiemetics): stop nausea. Headache, constipation, QT prolongation.", "\"Set\" the stomach.", "ondansetron, granisetron"),
        ),
        "Diabetes" to listOf(
            E("gli- / gly- … -ide", "Sulfonylureas: make the pancreas release insulin. Main risk: hypoglycemia (worse with alcohol or skipped meals).", "\"Glide\" the sugar down (sometimes too far).", "glipizide, glyburide, glimepiride"),
            E("-gliptin", "DPP-4 inhibitors (type 2 diabetes): low hypoglycemia risk on their own; watch for pancreatitis.", "\"Gliptin\": a gentle grip on sugar.", "sitagliptin, linagliptin"),
            E("-glutide", "GLP-1 agonists (injected): lower sugar and weight; nausea is common; watch for pancreatitis.", "\"Glute\": weight loss.", "semaglutide, liraglutide, dulaglutide"),
            E("-gliflozin", "SGLT2 inhibitors: sugar leaves in the urine. UTIs, yeast infections, dehydration; protect heart and kidneys.", "\"Flo\": sugar flows out in urine.", "empagliflozin, dapagliflozin"),
            E("-glitazone", "Thiazolidinediones: cause fluid retention: avoid in heart failure; check the liver.", "\"Zone\" of fluid.", "pioglitazone"),
        ),
        "Lungs" to listOf(
            E("-terol", "Beta-2 agonists: open the airways. Tremor, fast heart rate. Albuterol is the short-acting rescue inhaler; salmeterol is long-acting (never for rescue).", "\"Terol\" opens the airway ter-rific-ly fast.", "albuterol, salmeterol, formoterol"),
            E("-tropium", "Anticholinergic bronchodilators (COPD maintenance): dry mouth; ipratropium works fast, tiotropium once a day.", "\"Tropium\": dry tropics.", "ipratropium, tiotropium"),
            E("-lukast", "Leukotriene modifiers: prevent asthma attacks (not for rescue); watch for mood changes.", "\"Lukast\" = look ahead (prevention).", "montelukast"),
            E("-phylline", "Methylxanthines: bronchodilators with a narrow range (10–20 mcg/mL); toxicity: fast heart rate, seizures. Caffeine adds to the effect.", "\"Phyll\": like strong coffee.", "theophylline, aminophylline"),
            E("-sone / -olone", "Corticosteroids: high blood sugar, infection risk, slow healing, fluid retention. Give with food in the morning; never stop suddenly (taper).", "Steroids end in \"-sone\".", "prednisone, methylprednisolone, hydrocortisone"),
        ),
        "Brain & mood" to listOf(
            E("-pam / -lam", "Benzodiazepines: calm anxiety, stop seizures, sedate. Breathing slows (worse with opioids or alcohol); fall risk. Antidote: flumazenil.", "\"Pam\" and \"Lam\" are calm.", "lorazepam, diazepam, alprazolam, midazolam"),
            E("-triptyline", "Tricyclic antidepressants: dry mouth, constipation, drowsiness; very dangerous in overdose (heart).", "Tri = three rings.", "amitriptyline, nortriptyline"),
            E("-oxetine / -opram / -aline", "Mostly SSRI antidepressants: take 2–4+ weeks to work; watch for serotonin syndrome and suicidal thoughts early on (young adults). (Duloxetine is an SNRI.)", "SSRIs lift the mood slowly.", "fluoxetine, paroxetine, citalopram, sertraline"),
            E("-apine / -idone", "Atypical antipsychotics: weight gain, high sugar and lipids. Clozapine: watch WBC/ANC (agranulocytosis).", "", "quetiapine, olanzapine, clozapine, risperidone"),
            E("-triptan", "Migraine drugs: chest tightness; not for people with heart disease or uncontrolled BP.", "\"Trip\" away from the migraine.", "sumatriptan"),
            E("-barbital", "Barbiturates: sedation and seizures; breathing can slow.", "", "phenobarbital"),
        ),
        "Pain, immune & more" to listOf(
            E("-profen", "NSAIDs: GI bleeding and kidney injury risk; take with food.", "\"Pro-fen\": for pain.", "ibuprofen"),
            E("-caine", "Local anesthetics: numbness. Toxicity: ringing ears, metallic taste, seizures, arrhythmias.", "Co-caine numbs.", "lidocaine"),
            E("-curonium / -curium", "Neuromuscular blockers: paralyze, including breathing: only with a secured airway and ventilator. They give no sedation or pain relief.", "\"Cure\" all movement.", "vecuronium, rocuronium, cisatracurium"),
            E("-mab", "Monoclonal antibodies: infusion reactions and infection risk (screen for TB with TNF blockers).", "Monoclonal AntiBody.", "infliximab, adalimumab, trastuzumab"),
            E("-tinib", "Kinase inhibitors: targeted cancer drugs.", "", "imatinib"),
            E("-dronate", "Bisphosphonates (osteoporosis): take with a full glass of water on an empty stomach and stay upright 30 minutes.", "\"Drone\" stays up: stay upright.", "alendronate, risedronate"),
        ),
    )

    // ================================================================ antidotes

    private val antidotes = listOf(
        "Most tested" to listOf(
            E("Opioids", "Naloxone (Narcan): works in minutes but wears off before many opioids: keep watching breathing.", "Na-LOX-one locks out opioids.", "morphine, hydromorphone, fentanyl overdose"),
            E("Benzodiazepines", "Flumazenil: can trigger seizures in long-term benzo users.", "Flu-MAZE-nil gets you out of the benzo maze.", "lorazepam, midazolam overdose"),
            E("Heparin", "Protamine sulfate.", "PROtamine PROtects against heparin.", ""),
            E("Warfarin", "Vitamin K (phytonadione).", "Warfarin works against vitamin K, so vitamin K reverses it.", ""),
            E("Acetaminophen", "Acetylcysteine (Mucomyst / Acetadote).", "Acetaminophen ↔ ACETYLcysteine: same start.", "Smells like rotten eggs; give within 8–10 hours for best effect."),
            E("Digoxin", "Digoxin immune fab (DigiFab).", "\"Fab\" fixes dig.", ""),
            E("Magnesium sulfate", "Calcium gluconate.", "Mag down, calcium up.", "Toxicity: lost reflexes, slow breathing."),
            E("Insulin (hypoglycemia)", "Glucose: 15 g fast carbs if awake; IV dextrose (D50) or glucagon if not.", "", ""),
        ),
        "Also know" to listOf(
            E("Beta blockers", "Glucagon (and atropine for slow heart rate).", "", ""),
            E("Calcium channel blockers", "Calcium (chloride or gluconate).", "", ""),
            E("Anticholinergics (atropine)", "Physostigmine.", "", ""),
            E("Organophosphates / cholinergic crisis", "Atropine (and pralidoxime).", "", ""),
            E("Dabigatran", "Idarucizumab (Praxbind).", "", ""),
            E("Rivaroxaban / apixaban", "Andexanet alfa (Andexxa).", "", ""),
            E("Iron", "Deferoxamine.", "De-FER-oxamine: Fe is iron.", ""),
            E("Methotrexate", "Leucovorin (folinic acid).", "", ""),
            E("Methanol / ethylene glycol", "Fomepizole.", "", ""),
            E("Tricyclic antidepressants", "Sodium bicarbonate.", "", ""),
            E("Cyanide", "Hydroxocobalamin.", "", ""),
            E("Rocuronium / vecuronium", "Sugammadex.", "", ""),
            E("Malignant hyperthermia", "Dantrolene.", "", "From anesthesia gases or succinylcholine."),
            E("Lead", "Succimer, or edetate calcium disodium.", "", ""),
        ),
    )

    // ================================================================ high-alert meds & drug levels

    private val highAlert = listOf(
        "High-alert meds" to listOf(
            E("Insulin", "Check the glucose first; only regular insulin goes IV; a second nurse checks drips; know onset and peak. Low sugar: shaky, sweaty, confused.", "", ""),
            E("Heparin", "Bleeding precautions; aPTT (about 1.5–2.5× control) and platelets (HIT); a second nurse checks; antidote protamine.", "", ""),
            E("Warfarin", "INR usually 2–3; keep vitamin K foods steady (leafy greens); many drug interactions; antidote vitamin K.", "", ""),
            E("Opioids", "Check breathing and sedation before giving; hold for slow breathing per policy; naloxone at hand; prevent constipation.", "", ""),
            E("IV potassium chloride", "Never IV push or bolus: always diluted, on a pump, at the rate policy allows; check urine output first; cardiac monitor at higher rates.", "Potassium never pushed: \"K never pushed\".", ""),
            E("Magnesium sulfate (IV)", "Check reflexes (DTRs), breathing and urine output; toxicity: lost reflexes, slow breathing; antidote calcium gluconate.", "", ""),
            E("Digoxin", "Apical pulse a full minute; hold if under 60 (adults) per order. Toxicity: nausea, vision changes (yellow-green halos), arrhythmias; low K makes it worse.", "", ""),
            E("Chemotherapy", "Special handling and PPE; watch for extravasation; neutropenic precautions.", "", ""),
            E("Neuromuscular blockers", "They stop breathing: only with a secured airway and ventilator, plus sedation.", "", ""),
            E("IV sedation (propofol, midazolam)", "Breathing slows and BP drops: continuous monitoring.", "", ""),
            E("3% (hypertonic) saline", "Raises sodium fast: check Na often (correcting too fast can damage the brain).", "", ""),
        ),
        "Therapeutic drug levels" to listOf(
            E("Digoxin level", "0.5–2.0 ng/mL (heart failure often aims 0.5–0.8). Above 2: toxic.", "", ""),
            E("Lithium level", "0.6–1.2 mEq/L. Above 1.5: toxic (vomiting, diarrhea, tremor, confusion). Keep salt and fluids steady.", "", ""),
            E("Phenytoin level", "10–20 mcg/mL. Toxicity: nystagmus, unsteady gait, confusion; gum overgrowth with long use.", "", ""),
            E("Theophylline level", "10–20 mcg/mL. Toxicity: fast heart rate, restlessness, seizures.", "", ""),
            E("Valproic acid level", "50–100 mcg/mL. Watch the liver and platelets.", "", ""),
            E("Carbamazepine level", "4–12 mcg/mL. Watch blood counts.", "", ""),
            E("Gentamicin peak and trough", "Peak about 5–10 mcg/mL; trough under 2 mcg/mL. Draw the trough just before the next dose.", "", ""),
            E("Vancomycin trough", "Commonly 10–20 mcg/mL (many hospitals now dose by AUC). Watch kidneys; infuse slowly (red man / vancomycin flushing reaction).", "", ""),
        ),
    )

    // ================================================================ lab values & vital signs

    private val labs = listOf(
        "Electrolytes" to listOf(
            E("Sodium (Na⁺)", "135–145 mEq/L. Low: confusion, seizures. High: thirst, agitation.", "", ""),
            E("Potassium (K⁺)", "3.5–5.0 mEq/L. Low: weakness, cramps, arrhythmias (flat T, U waves). High: peaked T waves, arrhythmias.", "", ""),
            E("Calcium (total)", "9.0–10.5 mg/dL. Low: tingling, cramps, Chvostek and Trousseau signs. High: weakness, kidney stones.", "", ""),
            E("Magnesium (Mg²⁺)", "1.3–2.1 mEq/L. Low: tremor, hyperactive reflexes, arrhythmias. High: lost reflexes, slow breathing.", "", ""),
            E("Chloride (Cl⁻)", "98–106 mEq/L.", "", ""),
            E("Phosphorus", "3.0–4.5 mg/dL. Moves opposite to calcium.", "", ""),
        ),
        "Kidneys & sugar" to listOf(
            E("BUN", "10–20 mg/dL. High: kidney problems or dehydration.", "", ""),
            E("Creatinine", "About 0.6–1.2 mg/dL (a little lower in women). The best simple kidney check.", "", ""),
            E("Glucose (fasting)", "70–100 mg/dL (some books 70–110). Below 70: hypoglycemia.", "", ""),
            E("HbA1c", "Under 5.7% normal; 5.7–6.4% prediabetes; 6.5% or more diabetes; most diabetics aim under 7%.", "", ""),
            E("Urine specific gravity", "1.005–1.030. High: concentrated (dehydrated).", "", ""),
        ),
        "Blood counts" to listOf(
            E("Hemoglobin (Hgb)", "Men 14–18 g/dL; women 12–16 g/dL.", "", ""),
            E("Hematocrit (Hct)", "Men 42–52%; women 37–47% (about 3× the Hgb).", "", ""),
            E("WBC", "5,000–10,000/mm³. High: infection or inflammation. Low: infection risk (neutropenic precautions).", "", ""),
            E("Platelets", "150,000–400,000/mm³. Under 50,000: bleeding risk; under 20,000: spontaneous bleeding.", "", ""),
        ),
        "Clotting" to listOf(
            E("PT", "About 11–12.5 seconds.", "", ""),
            E("INR", "0.8–1.1 normal; usually 2–3 on warfarin.", "", ""),
            E("aPTT", "About 30–40 seconds; 1.5–2.5× control on heparin.", "Heparin → aPTT (\"heP→aPTT\"); warfarin → PT/INR (\"WPT\").", ""),
        ),
        "Blood gases (ABGs)" to listOf(
            E("pH", "7.35–7.45. Under 7.35 acidosis; over 7.45 alkalosis.", "", ""),
            E("PaCO₂", "35–45 mmHg. The lungs' (respiratory) part: high CO₂ = acid.", "ROME: Respiratory Opposite (pH and CO₂ go opposite), Metabolic Equal.", ""),
            E("HCO₃⁻", "22–26 mEq/L. The kidneys' (metabolic) part: high HCO₃ = base.", "", ""),
            E("PaO₂", "80–100 mmHg.", "", ""),
            E("SaO₂ / SpO₂", "95–100% (often 88–92% is the goal in COPD).", "", ""),
        ),
        "Other labs" to listOf(
            E("Albumin", "3.5–5.0 g/dL. Low: poor nutrition, swelling (edema).", "", ""),
            E("BNP", "Under 100 pg/mL. Higher: heart failure.", "", ""),
            E("Total cholesterol", "Under 200 mg/dL (LDL under 100 ideal, HDL 60 or more protective, triglycerides under 150).", "", ""),
            E("Total bilirubin", "0.3–1.0 mg/dL. High: jaundice (liver or red cell breakdown).", "", ""),
        ),
        "Vital signs (adult)" to listOf(
            E("Heart rate", "60–100 beats/min. Under 60 bradycardia; over 100 tachycardia.", "", ""),
            E("Respiratory rate", "12–20 breaths/min.", "", ""),
            E("Blood pressure", "Under 120/80 normal; MAP at least 65 keeps organs perfused.", "", ""),
            E("Temperature", "About 36.5–37.5 °C (97.7–99.5 °F); 38 °C (100.4 °F) or higher is a fever.", "", ""),
            E("Oxygen saturation", "95–100% on most patients.", "", ""),
        ),
    )

    // ================================================================ priority, delegation & safety

    private val priority = listOf(
        "Who first" to listOf(
            E("ABCs", "Airway, then Breathing, then Circulation: an airway problem comes first. (In CPR it's CAB: compressions first.)", "", ""),
            E("Maslow", "Physical needs first (oxygen, fluids, food), then safety, then love and belonging, esteem, self-actualization.", "", ""),
            E("Acute vs chronic", "A new or sudden change comes before an expected, long-standing finding.", "", ""),
            E("Unstable vs stable", "See the unstable or unexpected patient first; expected findings can wait.", "", ""),
            E("Actual vs potential", "An actual problem beats a risk for one.", "", ""),
            E("Assess first", "Nursing process ADPIE: collect data before acting, unless it's clearly an emergency.", "", ""),
        ),
        "Delegation" to listOf(
            E("What an RN can't delegate", "EAT: Evaluate, Assess, Teach. Also unstable patients and care planning.", "EAT: these stay on the RN's own plate.", ""),
            E("5 rights of delegation", "Right task, right circumstance, right person, right direction/communication, right supervision/evaluation.", "", ""),
            E("What UAP can do", "ADLs (bathing, feeding, toileting), ambulating, vital signs on stable patients, I&O, collecting specimens: and report back to the RN.", "", ""),
            E("What an LPN/LVN can do", "Care for stable, predictable patients: most meds, dressing changes, data collection, reinforcing teaching the RN started.", "", ""),
        ),
        "Isolation" to listOf(
            E("Airborne precautions", "N95 respirator and a negative-pressure room: measles, TB, varicella (and disseminated shingles).", "\"MTV\": Measles, TB, Varicella.", ""),
            E("Droplet precautions", "Surgical mask within about 3–6 ft: influenza, pertussis, meningococcal meningitis, mumps, rubella.", "", ""),
            E("Contact precautions", "Gown and gloves: MRSA, VRE, C. diff, scabies, lice, RSV.", "", ""),
            E("C. diff hand hygiene", "Soap and water: alcohol sanitizer doesn't kill the spores.", "", ""),
        ),
        "Meds, communication & safety" to listOf(
            E("Rights of medication administration", "Right patient, drug, dose, route, time and documentation (plus reason, response and the right to refuse).", "", ""),
            E("Patient identifiers", "Two identifiers (like name and date of birth), never the room number.", "", ""),
            E("Rule of 15 (hypoglycemia)", "Give 15 g fast carbs, recheck in 15 minutes, repeat if still low; if they can't swallow: glucagon or IV dextrose.", "", ""),
            E("SBAR", "How to call the provider: Situation, Background, Assessment, Recommendation.", "", ""),
            E("Fire: RACE and PASS", "RACE: Rescue, Alarm, Confine, Extinguish. Extinguisher PASS: Pull, Aim, Squeeze, Sweep.", "", ""),
            E("Restraints", "Least restrictive first; need an order; check skin and circulation often and release at least every 2 hours; tie with a quick-release knot to the bed frame, never the side rail.", "", ""),
            E("Therapeutic communication", "Open-ended questions and reflecting feelings. Avoid \"why\" questions, false reassurance and giving advice.", "", ""),
            E("\"Needs further teaching\" questions", "Pick the WRONG statement: the one that shows the patient misunderstood.", "", ""),
        ),
    )
}
