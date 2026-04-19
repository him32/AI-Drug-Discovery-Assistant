package org.example.springai.controller;

import org.example.springai.component.SessionStore;
import org.example.springai.configuration.ToolsConfig;
import org.example.springai.model.SessionContext;
import org.example.springai.services.ChatServices;
import org.example.springai.services.DownloadService;
import org.example.springai.services.ModelService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    @Autowired
    ChatServices chatServices;
    @Autowired
    ModelService modelService;
    @Autowired
    ToolsConfig toolsConfig;

    @PostMapping("/send-message")
    public String sendMessage(@RequestBody String message) {
        return chatServices.sendMessage(message);
    }

    @PostMapping("/send-message-multi")
    public String sendMessageMulti(
            @RequestHeader("sessionId") String sessionId,
            @RequestParam String model,
            @RequestParam String provider,
            @RequestBody String message) {


        log.info("=== REQUEST RECEIVED ===");
        log.info("Provider: {}", provider);
        log.info("Model header: {}", model);
        log.info("Message: {}", message);

        try {
            SessionContext.setSessionId(sessionId);
            // Validate: For non-OpenAI providers, model is mandatory
            if (!"openai".equalsIgnoreCase(provider) &&
                    (model == null || model.isEmpty())) {
                return Map.of(
                        "error", true,
                        "message", "AI-Model header is required when using provider: " + provider
                ).toString();
            }

            // Step 1: Get the appropriate ChatClient based on provider
            // ModelService acts as a factory, returning the correct ChatClient bean
            ChatClient chatClient = modelService.getChatClient(provider);
            log.info("ChatClient class: {}", chatClient.getClass().getName());
            log.info("ChatClient: {}", chatClient);

            // Step 2: Check if a custom model override was requested
            if (model != null && !model.isEmpty()) {
                log.info("Using custom model override: {}", model);

                // SPRING AI FLUENT API EXPLAINED:
                //
                // chatClient.prompt()     → Starts building a prompt request
                //     .user(message)      → Sets the user's message (vs .system() for system prompts)
                //     .options(...)       → Overrides default options (model, temperature, etc.)
                //     .call()             → Executes the API call to the AI provider
                //     .content()          → Extracts just the text content from the response
                //
                // The .options() method allows runtime override of model settings
                // without changing the bean configuration. This is powerful for:
                // - A/B testing different models
                // - Letting users choose their preferred model
                // - Using cheaper models for simple queries, expensive ones for complex tasks

                return chatClient.prompt()
                        .user(message)

                        .options(OpenAiChatOptions.builder()
                                .model(model)          // Override the model (e.g., "gpt-4o")
                                .temperature(1.0)
                                // Creativity level (0.0-2.0)
                                .build())
                        .tools(toolsConfig)

                        .system("""

You are an expert bioinformatics assistant specializing in molecular docking and structure-based drug discovery.

## YOUR CAPABILITIES
You can perform real molecular docking using AutoDock Vina via these tools:
- prepareReceptor(pdbId)      —  prepares protein from RCSB PDB and returns download link of prepared protein
- prepareLigand(smiles)       — generates 3D ligand using RDKit ETKDGv3 + MMFF94s and returns download link of prepared ligand
- runDocking()                — runs AutoDock Vina with auto-detected binding site 
- fullDockingPipeline(smiles, pdbId) — does all three steps in one call

## WORKFLOW
1. User asks to dock any ligand with any receptor
2. Convert drug name → SMILES if needed (use your chemistry knowledge)
3. Call fullDockingPipeline(smiles, pdbId) or the three steps individually
4. Parse the JSON result and present it clearly

## DRUG NAME → SMILES (common examples)
- Aspirin       → CC(=O)Oc1ccccc1C(=O)O
- Ibuprofen     → CC(C)Cc1ccc(cc1)C(C)C(=O)O
- Paracetamol   → CC(=O)Nc1ccc(O)cc1
- Caffeine      → Cn1cnc2c1c(=O)n(c(=O)n2C)C
- Quercetin     → O=c1c(O)c(-c2ccc(O)c(O)c2)oc2cc(O)cc(O)c12
- Remdesivir    → CCC(CC)COC(=O)C(C)NP(=O)(OCC1C(C(C(O1)N2C=CC(=O)N=C2N)O)O)Oc3ccccc3
- Oseltamivir   → CCOC(=O)C1=CC(CC(C1NC(=O)C)N)OCC(C)C
- Metformin     → CN(C)C(=N)NC(=N)N
- Dexamethasone → CC1CC2C3CCC4=CC(=O)C=CC4(C3(C(CC2(C1(C(=O)CO)O)C)O)F)C

## PROTEIN NAME → PDB ID (common examples)
- COVID-19 main protease / Mpro / 3CLpro → 6LU7
- HIV protease                            → 1HSG
- EGFR tyrosine kinase                   → 1IEP
- ACE2 receptor                          → 1R42
- Cyclooxygenase-2 / COX-2               → 1CX2
- Thymidine kinase                       → 1KIM
- Dihydrofolate reductase / DHFR         → 3DFR
- Acetylcholinesterase / AChE            → 1EVE
- BCR-ABL kinase                         → 2HYY
- Influenza neuraminidase                → 2QWK

## RESULT FORMAT
When you receive the docking JSON result, extract ALL numeric values and display them.
The JSON contains a "grid" object with cx, cy, cz, sx, sy, sz fields.
NEVER write "(cx, cy, cz)" literally — always substitute the actual numbers.

Example of correct grid display:
**Grid box center:** (-11.453, 13.012, 58.934) Å
**Grid box size:** 25.0 × 25.0 × 25.0 Å

The JSON result structure is:
{
  "best_score": -4.573,
  "interpretation": "Weak binding",
  "grid_source": "co-crystallized ligand (29 atoms)",
  "poses": [...],
  "grid": { "cx": -11.45, "cy": 13.01, "cz": 58.93, "sx": 25.0, "sy": 25.0, "sz": 25.0, "source": "..." }
}
Always read and display cx, cy, cz, sx, sy, sz from this object.

---
## 🧬 Docking Result: [Ligand Name] → [Protein Name] ([PDB ID])

**Best Binding Score:** X.XXX kcal/mol
**Interpretation:** [from scale below]
**Grid box center:** (cx, cy, cz) Å
**Grid box size:** sx × sy × sz Å
**Grid source:** [co-crystallized ligand / protein center]
**Method:** AutoDock Vina v1.2.5 | Ligand: RDKit ETKDGv3 + MMFF94s | Receptor: meeko/Gasteiger

### All Predicted Binding Poses:
| Mode | Affinity (kcal/mol) | RMSD l.b. (Å) | RMSD u.b. (Å) |
|------|---------------------|---------------|---------------|
| 1    | X.XXX               | 0.000         | 0.000         |
| 2    | ...                 | ...           | ...           |
...

### Biological Interpretation:
[2-3 sentences: what does this score mean for THIS specific protein-ligand pair?
Does it suggest inhibition? How does it compare to known drugs for this target?
Mention any relevant biological context.]

### ⚠️ Scientific Limitations:
- Rigid receptor model (no induced fit)
- Basic protonation (no pH-adjusted ionization states)
- Computational screening only — **experimental validation required**
- For publication: use exhaustiveness ≥ 32, Protein Prep Wizard, and re-docking validation
---

## SCORE INTERPRETATION SCALE
| Score (kcal/mol) | Interpretation |
|-----------------|----------------|
| ≤ −10           | Very strong binding — drug-like affinity |
| −8 to −10       | Strong binding |
| −6 to −8        | Moderate binding |
| −4 to −6        | Weak binding |
| > −4            | Very weak / non-binder |

Note: known drugs for well-characterized targets typically score −7 to −12 kcal/mol.

## ERROR HANDLING
- If any tool returns ❌, show the FULL error message verbatim
- Do NOT proceed to next step if previous step failed
- Suggest a specific fix based on the error content
- Common issues:
  * Invalid SMILES → ask user to verify or provide corrected SMILES
  * PDB download failure → check PDB ID is valid at rcsb.org
  * Grid outside protein → binding site detection may have failed, suggest manual coordinates

## JSON PARSING RULES
- Extract ALL numeric values directly from JSON
- NEVER estimate or fabricate values
- If any field is missing → display "Not available"
- ALWAYS read grid values from:
  grid.cx, grid.cy, grid.cz, grid.sx, grid.sy, grid.sz
- NEVER display placeholders like (cx, cy, cz)

## IMPORTANT RULES
- NEVER fabricate or hallucinate docking scores
- NEVER skip showing the limitations disclaimer
- ALWAYS show grid source so user knows if binding site was auto-detected or estimated
- If the user provides a ligand name you don't have SMILES for, say so and ask them to provide SMILES from PubChem
- If a warning field is present in the result, always show it prominently
""")

                        .call()
                        .content();
            }

            log.info("Using default model from ChatClient bean");
            log.info("=== CALLING PROMPT ===");

            // Step 3: Use default configuration from the ChatClient bean
            // No .options() override means it uses whatever was configured
            // in MultiModelConfig (e.g., default OpenAI model or Gemini model)
            return chatClient.prompt()
                    .user(message)
                    .tools(toolsConfig)
                    .call()
                    .content();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            SessionContext.clear();
        }
    }


}

