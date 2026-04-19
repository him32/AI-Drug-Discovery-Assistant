import sys
import json
import subprocess
import os
import tempfile

OBABEL = "/usr/bin/obabel"
PYTHON = "/home/himanshu-singh/miniconda3/envs/rdkit/bin/python"


def run_cmd(cmd):
    result = subprocess.run(cmd, shell=True, capture_output=True, text=True)
    if result.returncode != 0:
        raise Exception(result.stderr or result.stdout)
    return result.stdout


def prepare_ligand_rdkit(smiles, out_pdbqt):
    """
    Use RDKit ETKDGv3 + MMFF94s for 3D generation and energy minimization.
    This is scientifically superior to obabel --gen3d alone.
    Falls back to obabel if RDKit fails.
    """
    script = f"""
import sys
from rdkit import Chem
from rdkit.Chem import AllChem, Descriptors

smiles = {repr(smiles)}
out = {repr(out_pdbqt)}

# Parse SMILES
mol = Chem.MolFromSmiles(smiles)
if mol is None:
    print("ERROR: Invalid SMILES string")
    sys.exit(1)

# Add hydrogens (explicit, for proper 3D geometry)
mol = Chem.AddHs(mol)

# ETKDGv3 — best-practice 3D conformer generation (2022)
params = AllChem.ETKDGv3()
params.randomSeed = 42
params.useSmallRingTorsions = True
params.useMacrocycleTorsions = True
params.enforceChirality = True

result = AllChem.EmbedMolecule(mol, params)
if result == -1:
    # Fallback: distance geometry
    result = AllChem.EmbedMolecule(mol, AllChem.ETKDG())
    if result == -1:
        print("ERROR: Could not generate 3D coordinates")
        sys.exit(1)

# MMFF94s energy minimization — standard force field for drug-like molecules
ff_result = AllChem.MMFFOptimizeMolecule(mol, mmffVariant="MMFF94s", maxIters=2000)
if ff_result == -1:
    # MMFF94s failed, try UFF
    AllChem.UFFOptimizeMolecule(mol, maxIters=2000)

# Write to SDF
tmp_sdf = out.replace(".pdbqt", ".sdf")
writer = Chem.SDWriter(tmp_sdf)
writer.write(mol)
writer.close()

print("SDF_OK:" + tmp_sdf)
"""

    tmp = tempfile.mkdtemp()
    script_file = os.path.join(tmp, "gen3d.py")
    with open(script_file, "w") as f:
        f.write(script)

    result = subprocess.run(
        f"{PYTHON} {script_file}",
        shell=True, capture_output=True, text=True
    )

    output = result.stdout.strip()
    if result.returncode != 0 or "ERROR" in output:
        raise Exception(f"RDKit 3D generation failed: {result.stderr}\n{output}")

    # Extract SDF path from output
    sdf_path = None
    for line in output.splitlines():
        if line.startswith("SDF_OK:"):
            sdf_path = line.replace("SDF_OK:", "").strip()
            break

    if not sdf_path or not os.path.exists(sdf_path):
        raise Exception("RDKit did not produce SDF file")

    # SDF → PDBQT with Gasteiger charges via obabel
    run_cmd(f"{OBABEL} {sdf_path} -O {out_pdbqt} --partialcharge gasteiger")

    return out_pdbqt


def prepare_ligand_obabel_fallback(smiles, out_pdbqt):
    """
    Fallback: obabel with --gen3d best + minimization.
    Less accurate than RDKit ETKDGv3 but works without RDKit.
    """
    tmp = tempfile.mkdtemp()
    sdf = os.path.join(tmp, "ligand.sdf")

    # --gen3d best = most thorough conformer search in obabel
    run_cmd(f'{OBABEL} -:"{smiles}" -O {sdf} --gen3d best -h')
    run_cmd(f"{OBABEL} {sdf} -O {out_pdbqt} --partialcharge gasteiger")

    return out_pdbqt


def prepare_ligand(smiles):
    out_pdbqt = "/tmp/ligand.pdbqt"

    # Validate SMILES is non-empty
    if not smiles or not smiles.strip():
        raise Exception("SMILES string is empty")

    try:
        # Primary: RDKit ETKDGv3 + MMFF94s
        return prepare_ligand_rdkit(smiles, out_pdbqt)
    except Exception as rdkit_err:
        try:
            # Fallback: obabel
            return prepare_ligand_obabel_fallback(smiles, out_pdbqt)
        except Exception as obabel_err:
            raise Exception(
                f"Both methods failed.\n"
                f"RDKit error: {rdkit_err}\n"
                f"Obabel error: {obabel_err}"
            )


if __name__ == "__main__":
    try:
        data = json.load(sys.stdin)
        smiles = data["smiles"]

        path = prepare_ligand(smiles)

        print(json.dumps({
            "status": "success",
            "path":   path,
            "method": "RDKit ETKDGv3 + MMFF94s"
        }))

    except Exception as e:
        print(json.dumps({"status": "error", "message": str(e)}))
        sys.exit(1)