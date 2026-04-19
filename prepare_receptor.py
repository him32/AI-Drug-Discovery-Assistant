import sys
import json
import requests
import subprocess
import os
import tempfile

MEEKO = "/home/himanshu-singh/miniconda3/envs/rdkit/bin/mk_prepare_receptor.py"
PYTHON = "/home/himanshu-singh/miniconda3/envs/rdkit/bin/python"


def run_cmd(cmd):
    result = subprocess.run(cmd, shell=True, capture_output=True, text=True)
    if result.returncode != 0:
        raise Exception(result.stderr or result.stdout)
    return result.stdout


def download_pdb(pdb_id, path):
    url = f"https://files.rcsb.org/download/{pdb_id.upper()}.pdb"
    r = requests.get(url, timeout=30)
    if r.status_code != 200:
        raise Exception(f"Failed to download PDB {pdb_id} (HTTP {r.status_code})")
    with open(path, "w") as f:
        f.write(r.text)


def clean_pdb(pdb_file, clean_file):
    """
    Keep only ATOM records (protein heavy atoms).
    Remove HETATM (ligands/cofactors/water), ANISOU, and alternate conformations.
    Keep only the first alternate conformation (altloc A or blank).
    """
    with open(pdb_file) as fin, open(clean_file, "w") as fout:
        for line in fin:
            record = line[:6].strip()

            # Skip non-ATOM records
            if record not in ("ATOM", "TER", "END"):
                continue

            # Skip alternate conformations — keep only blank or 'A'
            if record == "ATOM":
                altloc = line[16]
                if altloc not in (" ", "A"):
                    continue
                # Blank out the altloc field so tools don't complain
                line = line[:16] + " " + line[17:]

            fout.write(line)


def get_binding_site(pdb_id, pdb_file):
    """
    Calculate binding site center and box size from co-crystallized HETATM ligand.
    Falls back to protein geometric center if no ligand found.

    Returns dict with cx, cy, cz, sx, sy, sz, source.
    """
    # Residues to ignore — water, ions, common solvents/additives
    SKIP_RESIDUES = {
        "HOH", "WAT", "H2O", "DOD",           # water
        "SO4", "PO4", "ACT", "EDO", "GOL",    # salts/solvents
        "BME", "DMS", "MPD", "PEG", "PGE",    # crystallization agents
        "NA",  "MG",  "ZN",  "CA",  "CL",     # ions
        "K",   "FE",  "MN",  "NI",  "CU",
        "NO3", "CO3", "IOD", "BR",  "F",
    }

    ligand_coords = []
    protein_coords = []

    with open(pdb_file) as f:
        for line in f:
            if line.startswith("HETATM"):
                resname = line[17:20].strip()
                if resname not in SKIP_RESIDUES:
                    try:
                        x = float(line[30:38])
                        y = float(line[38:46])
                        z = float(line[46:54])
                        ligand_coords.append((x, y, z))
                    except ValueError:
                        continue
            elif line.startswith("ATOM"):
                try:
                    x = float(line[30:38])
                    y = float(line[38:46])
                    z = float(line[46:54])
                    protein_coords.append((x, y, z))
                except ValueError:
                    continue

    if ligand_coords:
        cx = sum(c[0] for c in ligand_coords) / len(ligand_coords)
        cy = sum(c[1] for c in ligand_coords) / len(ligand_coords)
        cz = sum(c[2] for c in ligand_coords) / len(ligand_coords)

        xs = [c[0] for c in ligand_coords]
        ys = [c[1] for c in ligand_coords]
        zs = [c[2] for c in ligand_coords]

        # Box = ligand spread + 10 Å padding each side, minimum 22 Å
        sx = max(22.0, (max(xs) - min(xs)) + 20.0)
        sy = max(22.0, (max(ys) - min(ys)) + 20.0)
        sz = max(22.0, (max(zs) - min(zs)) + 20.0)
        source = f"co-crystallized ligand ({len(ligand_coords)} atoms)"

    elif protein_coords:
        cx = sum(c[0] for c in protein_coords) / len(protein_coords)
        cy = sum(c[1] for c in protein_coords) / len(protein_coords)
        cz = sum(c[2] for c in protein_coords) / len(protein_coords)
        sx = sy = sz = 30.0
        source = "protein geometric center (no ligand found — verify manually)"

    else:
        raise Exception(f"No coordinates found in PDB {pdb_id}")

    return {
        "cx": round(cx, 3),
        "cy": round(cy, 3),
        "cz": round(cz, 3),
        "sx": round(sx, 1),
        "sy": round(sy, 1),
        "sz": round(sz, 1),
        "source": source,
    }


def prepare_receptor(pdb_id):
    tmp = tempfile.mkdtemp()
    pdb_file   = os.path.join(tmp, f"{pdb_id}.pdb")
    clean_file = os.path.join(tmp, f"{pdb_id}_clean.pdb")
    pdbqt_out  = f"/tmp/{pdb_id.upper()}.pdbqt"

    # 1. Download
    download_pdb(pdb_id, pdb_file)

    # 2. Calculate binding site BEFORE cleaning (need HETATM for this)
    binding_site = get_binding_site(pdb_id, pdb_file)

    # 3. Clean PDB — remove HETATM/water/alt-conformations
    clean_pdb(pdb_file, clean_file)

    # 4. Prepare PDBQT with meeko
    run_cmd(
        f"{PYTHON} {MEEKO}"
        f" --read_pdb {clean_file}"
        f" --write_pdbqt {pdbqt_out}"
        f" --allow_bad_res"
        f" --charge_model gasteiger"
    )

    if not os.path.exists(pdbqt_out):
        raise Exception(f"meeko did not produce output file: {pdbqt_out}")

    return pdbqt_out, binding_site


if __name__ == "__main__":
    try:
        data = json.load(sys.stdin)
        pdb_id = data["pdbId"]

        path, site = prepare_receptor(pdb_id)

        print(json.dumps({
            "status":       "success",
            "path":         path,
            "binding_site": site
        }))

    except Exception as e:
        print(json.dumps({"status": "error", "message": str(e)}))
        sys.exit(1)