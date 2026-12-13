"""Run one command against a fresh PostgreSQL cluster on loopback; always stop the cluster."""
import argparse
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile

def run(bin_dir, command, root=None, log_file=None):
    with tempfile.TemporaryDirectory(prefix="aether-pg-",dir=root) as tmp:
        folder=Path(tmp)
        with socket.socket() as listener:
            listener.bind(("127.0.0.1",0))
            port=listener.getsockname()[1]
        pg_ctl=str(bin_dir/"pg_ctl")
        suffix=".exe" if os.name=="nt" else ""
        pg_ctl+=suffix
        subprocess.run([str(bin_dir/("initdb"+suffix)),"-D",str(folder/"data"),"-A","trust","-U","aether","-E","UTF8","--no-locale"],check=True,stdout=subprocess.DEVNULL)
        env=os.environ.copy()
        env.update(AETHER_PG_URL=f"jdbc:postgresql://127.0.0.1:{port}/postgres",AETHER_PG_USER="aether",AETHER_PG_PASSWORD="",
                   AETHER_STATE_DIR=str(folder/"owners"))
        flags=f"-h 127.0.0.1 -p {port} -c shared_buffers=32MB"
        if os.name!="nt": flags+=" -c unix_socket_directories=''"
        log_path = log_file.resolve() if log_file else folder / "postgres.log"
        if log_file:
            log_path.open("x").close()
        launch=subprocess.run([pg_ctl,"-D",str(folder/"data"),"-o",flags,"-l",str(log_path),"-w","start"])
        if launch.returncode:
            raise RuntimeError(log_path.read_text(errors="replace"))
        try:
            return subprocess.run(command,env=env).returncode
        finally:
            subprocess.run([pg_ctl,"-D",str(folder/"data"),"-m","fast","-w","stop"],check=True)
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--cluster-parent",type=Path,help="Existing directory for isolated, automatically removed database clusters.")
    p.add_argument("--log-file",type=Path,help="Retain this isolated server's diagnostic log at a new path.")
    p.add_argument("pg_bin",type=Path)
    p.add_argument("command",nargs=argparse.REMAINDER)
    a=p.parse_args()
    raise SystemExit(run(a.pg_bin.resolve(),a.command,root=a.cluster_parent,log_file=a.log_file))
