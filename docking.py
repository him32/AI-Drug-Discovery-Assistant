import sys
import json
import subprocess
import os
import tempfile
import re

VINA = "/usr/bin/vina"


def run_cmd(cmd):
    result = subprocess.run(cmd, shell=True, capture_output=True, text=True)
    # Vina writes progress + results to stderr
    return result.stdout + result.stderr, result.returncode


def parse_poses(output):
    """
    Parse all docking poses from Vina output table.
    Table format:
       mode |   affinity | dist from best mode
            | (kcal/mol) | rmsd l.b.| rmsd u.b.
      ------+------------+----------+----------
         1       -7.2          0          0
    """
    poses = []
    for line in output.splitlines():
        stripped = line.strip()
        match = re.match(r'^(\d+)\s+([-\d.]+)\s+([\d.]+)\s+([\d.]+)$', stripped)
        if match:
            poses.append({
                "mode":     int(match.group(1)),
                "affinity": float(match.group(2)),
                "rmsd_lb":  float(match.group(3)),
                "rmsd_ub":  float(match.group(4))
            })
    return poses


def interpret_score(score):
    if score <= -10:
        return "Very strong binding — drug-like affinity"
    elif score <= -8:
        return "Strong binding"
    elif score <= -6:
        return "Moderate binding"
    elif score <= -4:
        return "Weak binding"
    else:
        return "Very weak / no significant binding"


def validate_redocking(poses):
    """
    Sanity check: warn if top pose spread is suspicious.
    In a valid docking run, poses 2-9 should have RMSD > 0 from pose 1.
    If all RMSDs are 0, something may be wrong with the setup.
    """
    if len(poses) < 2:
        return None
    all_rmsd_zero = all(p["rmsd_lb"] == 0.0 for p in poses[1:])
    if all_rmsd_zero:
        return "Warning: All poses have RMSD=0 — grid box may be misplaced or too small"
    return None

def dock(receptor, ligand, pdb_id=None, binding_site=None):
    tmp = tempfile.mkdtemp()
    output = os.path.join(tmp, "out.pdbqt")

    if binding_site:
        cx = binding_site.get("cx", 0)
        cy = binding_site.get("cy", 0)
        cz = binding_site.get("cz", 0)
        sx = binding_site.get("sx", 25)
        sy = binding_site.get("sy", 25)
        sz = binding_site.get("sz", 25)
        site_source = binding_site.get("source", "provided")
    else:
        cx = cy = cz = 0
        sx = sy = sz = 30
        site_source = "default (0,0,0) — unreliable"

    cmd = (
        f"{VINA} --receptor {receptor} --ligand {ligand} "
        f"--center_x {cx} --center_y {cy} --center_z {cz} "
        f"--size_x {sx} --size_y {sy} --size_z {sz} "
        f"--out {output} "
        f"--exhaustiveness 16 "
        f"--num_modes 9 "
        f"--energy_range 3"
    )

    full_output, returncode = run_cmd(cmd)

    if returncode != 0 and "mode" not in full_output:
        raise Exception(f"Vina failed (exit {returncode}):\n{full_output}")

    poses = parse_poses(full_output)

    if not poses:
        raise Exception(
            f"Could not parse docking results.\n"
            f"Vina output:\n{full_output}"
        )

    warning = validate_redocking(poses)

    return poses[0]["affinity"], poses, output, site_source, warning, cx, cy, cz, sx, sy, sz

if __name__ == "__main__":
    try:
        data = json.load(sys.stdin)
        receptor     = data["receptor"]
        ligand       = data["ligand"]
        pdb_id       = data.get("pdbId", "")
        binding_site = data.get("binding_site", None)

        score, poses, out_path, site_source, warning, cx, cy, cz, sx, sy, sz = dock(
            receptor, ligand, pdb_id, binding_site
        )

        result = {
            "status":         "success",
            "best_score":     score,
            "interpretation": interpret_score(score),
            "unit":           "kcal/mol",
            "poses":          poses,
            "grid": {
                "cx":     cx,
                "cy":     cy,
                "cz":     cz,
                "sx":     sx,
                "sy":     sy,
                "sz":     sz,
                "source": site_source
            },
            "disclaimer": (
                "⚠️ Computational screening result only. "
                "Rigid receptor, basic preparation. "
                "Experimental validation required before drawing conclusions."
            )
        }

        if warning:
            result["warning"] = warning

        print(json.dumps(result))

    except Exception as e:
        print(json.dumps({"status": "error", "message": str(e)}))
        sys.exit(1)
