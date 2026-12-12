# Histórico do BYD Max

## 0.5.1 • em desenvolvimento • código 12

- R3 · Teste no Song Pro confirmou exportação legível e acesso negado à velocidade e às estatísticas da BYD. O painel continua usando GPS.
- R3 · Salvar .txt confere os bytes após fechar e reler o arquivo e mostra tamanho e caminho na central. Não substitui arquivos anteriores.
- Teste DiLink solicita as permissões de execução disponíveis para velocidade e estatísticas, sem pedir escrita.
- Migração SQLite v1 → v2 com cinco métricas opcionais por viagem. Checkpoints atualizam a linha existente sem substituir os demais campos.
- Segurança por padrão fechado e estados de capacidade por operação. Sem acionamento físico ou mapeamento de marcha homologado.
- Diagnóstico de disponibilidade das interfaces de pneus, motor, luzes e áudio.
- Testes de migração, preservação de métricas, autorização e recusa com telemetria inválida.

## 0.5.0 • código 11

Base com telemetria, histórico SQLite v1 e barra global.
