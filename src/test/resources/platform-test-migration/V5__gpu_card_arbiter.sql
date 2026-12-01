-- The card arbiter of a GPU (gpu-control's /gpu/lease): programs that share the card take turns through it. The token is encrypted with the
-- key of the installation. A lock says what the card must hold for it: models of the llama-server routers and containers.
ALTER TABLE gpus ADD COLUMN arbiter_url varchar(2000);
ALTER TABLE gpus ADD COLUMN arbiter_token clob;
ALTER TABLE gpu_locks ADD COLUMN card_models varchar(2000);
ALTER TABLE gpu_locks ADD COLUMN card_containers varchar(2000);
