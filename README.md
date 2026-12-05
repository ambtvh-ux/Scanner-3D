# Scanner 3D (Android) — versão 0.2

App Android que escaneia objetos em 3D com a câmera do celular e exporta para impressão 3D
em **STL, OBJ, PLY e 3MF** (em milímetros, com Z para cima, peça apoiada em Z = 0).

## Como funciona

1. **ARCore Depth API** dá, a cada quadro, uma imagem de profundidade + a posição exata do celular.
   Funciona na maioria dos celulares Android com ARCore (não precisa de sensor LiDAR/ToF).
2. **Fusão TSDF** (`core/fusion/TsdfVolume.kt`): todos os quadros são somados num cubo de
   40 cm × 40 cm × 40 cm com 128³ voxels (~3 mm cada), direto no celular, sem internet.
3. **Malha inteligente** (`core/fusion/Reconstruction.kt`), pensada para dar resultado com poucas voltas:
   - o que ficou escondido atrás do objeto conta como interior (casco visual);
   - o que nunca entrou na câmera é completado com interpolação suave (`HoleFiller.kt`);
   - a mesa é cortada reto, o fundo fecha plano e a malha sai **fechada (estanque)**;
   - medidas de perto pesam mais; sujeira solta é removida; o ruído é suavizado sem encolher a peça.
   Em teste simulado com **só meia volta e 8 quadros**, o volume da peça ficou a 2,4% do real
   (o método simples errava 44%). Com a volta completa, 1,1%.
4. **Exportadores** (`core/export/Exporters.kt`): STL binário, OBJ, PLY binário e 3MF.
   O botão Exportar abre o menu de compartilhar do Android (Drive, WhatsApp, e-mail,
   "Salvar em Arquivos", app da impressora…).

## Uso

1. Coloque o objeto sobre uma mesa com boa luz e textura em volta (evite mesa branca lisa).
2. Abra o app e mova o celular até ele reconhecer a mesa.
3. Toque no objeto para posicionar o cubo de escaneamento.
4. Toque **Iniciar** e dê a volta completa no objeto devagar, a uns 30–60 cm, olhando também de cima.
5. **Pausar** → **Exportar** → escolha os formatos.

## Compilar

Abra a pasta no **Android Studio** (Ladybug ou mais novo) e rode no celular via USB.
Os testes do núcleo rodam sem Android: `./gradlew :core:test`.

## Limitações conhecidas (v0.1)

- Qualidade ~3–5 mm: bom para objetos de 10–40 cm; detalhes finos se perdem.
- Sem cor/textura ainda (STL e 3MF de impressão normalmente não usam).
- Partes nunca vistas são "adivinhadas" de forma suave: para detalhe real, olhe todos os lados.
- Não há prévia 3D da malha dentro do app ainda.
- Objetos brilhantes, transparentes ou muito escuros escaneiam mal (limite da câmera).

## Próximos passos possíveis

- Prévia 3D da malha e do cubo de escaneamento na tela.
- Tamanho do cubo ajustável e suavização da malha.
- Modo fotogrametria (fotos → processamento na nuvem ou no PC) para mais detalhe.
- Cor por vértice em PLY/OBJ/3MF.

## APK automático

A cada envio para o GitHub, o workflow `.github/workflows/build-apk.yml` roda os testes, gera
o `.apk` e publica na página **Releases** do repositório. No celular, abra a release mais nova,
baixe o `.apk` e permita "instalar apps desconhecidos" quando o Android pedir.
