# Spike host: OpenPATH on an Azure VM

Throwaway host for the OpenPATH spike (plan 1 of 4). Delete it when the spike ends (see "Tear down").

| Item | Value |
| --- | --- |
| VM size | Standard_B2ms (2 vCPU, 8 GB RAM), Ubuntu 22.04 |
| Region | _fill in: the region the university's policy names_ |
| DNS name (`SPIKE_HOST`) | _fill in: e.g. `uni-travel-spike.<region>.cloudapp.azure.com`_ |
| Server image | `ghcr.io/e-mission/e-mission-server:v5.0.1` (latest release tag on 2026-12-13) |
| Created on / deleted on | _fill in_ / _fill in_ |

## What runs

`docker-compose.yml` starts four services:

- `db`: MongoDB 8.0 on a named volume. It has no published port, so it's reachable only as `db` inside the Compose network.
- `web`: the e-mission web app on port 8080, reached only through Caddy.
- `intake`: the same image, running `bin/intake_multiprocess.py 2` once an hour.
- `caddy`: gets a Let's Encrypt certificate for `SPIKE_HOST` and serves:
  - `https://<SPIKE_HOST>/api/...` proxied to `web:8080/...`
  - `https://<SPIKE_HOST>/configs/<name>.nrel-op.json` from `configs/`

## 1. Create the VM (Azure CLI)

Run these from a machine signed in with `az login` to the university subscription. Replace the values in capitals.

```bash
RG=travel-diary-spike
LOC=REGION_FROM_UNIVERSITY_POLICY
DNS=uni-travel-spike            # becomes $DNS.$LOC.cloudapp.azure.com
MYIP=$(curl -s https://api.ipify.org)

az group create -n $RG -l $LOC
az vm create -g $RG -n spike-vm --image Ubuntu2204 --size Standard_B2ms \
  --admin-username azureuser --generate-ssh-keys \
  --public-ip-sku Standard --public-ip-address-dns-name $DNS \
  --nsg-rule NONE
NSG=$(az network nsg list -g $RG --query "[0].name" -o tsv)
az network nsg rule create -g $RG --nsg-name $NSG -n ssh-builder-only --priority 100 \
  --access Allow --protocol Tcp --destination-port-ranges 22 --source-address-prefixes $MYIP/32
az network nsg rule create -g $RG --nsg-name $NSG -n web --priority 110 \
  --access Allow --protocol '*' --destination-port-ranges 80 443 --source-address-prefixes Internet
```

Record the region and the DNS name (`az vm show -d -g $RG -n spike-vm --query fqdns -o tsv`) in the table above.

## 2. Install Docker on the VM

```bash
ssh azureuser@$SPIKE_HOST
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER && exit   # log back in so the group applies
```

## 3. Bring the stack up

Copy this `infra/` folder to the VM, for example with `scp -r infra azureuser@$SPIKE_HOST:~/`, then on the VM:

```bash
cd ~/infra
cp .env.example .env && nano .env     # set SPIKE_HOST to the VM's DNS name
# Put the real host and contact email into the study config
sed -i "s/SPIKE_HOST/$(grep ^SPIKE_HOST= .env | cut -d= -f2)/; s/SPIKE_ADMIN_EMAIL/you@your-university.ac.uk/g" \
  configs/uni-travel-spike.nrel-op.json
docker compose up -d && docker compose ps
```

Expected: `db`, `web`, `intake` and `caddy` are all `running`.

## 4. Verify

```bash
curl -s -o /dev/null -w '%{http_code}\n' https://$SPIKE_HOST/api/
curl -s https://$SPIKE_HOST/configs/uni-travel-spike.nrel-op.json | jq -r .server.connectUrl
docker compose logs web | grep -i "config"
```

Expected:

- The first command prints anything except `502`. A 404 or a redirect from the web app proves Caddy reaches it.
- The second prints `https://<SPIKE_HOST>/api/`.
- The web log shows `Successfully downloaded config ... Travel diary spike (internal test)`. If it says `Unable to download study config`, the web app started before Caddy had its certificate: run `docker compose restart web intake`.

## Export trips (Task 4 Step 4 and Task 7 Step 1)

```bash
docker compose exec web bash -c "source setup/activate.sh && \
  ./e-mission-py.bash bin/debug/export_participants_trips_csv.py --all START_DAY END_DAY_PLUS_1 /tmp/spike_"
docker compose cp web:/tmp/spike__participant_table.csv ../eval/exports/
docker compose cp web:/tmp/spike__trip_table.csv ../eval/exports/
```

The export writes one `_trip_table.csv` for all participants, plus `_participant_table.csv`, which maps each user to their opcode. `eval/evaluate.py` uses both. The script then fails while writing `_demographic_table.csv`, because the spike has no onboarding survey. That error is expected and the two files above are already written.

## Tear down

```bash
docker compose down -v                 # on the VM: removes containers and the Mongo volume
az group delete -n travel-diary-spike  # from your machine: deletes the VM, disks, IP and NSG
```

Record the deletion date in the table above and in `../REPORT.md`.
