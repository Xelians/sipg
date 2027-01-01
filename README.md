# SipG

## Présentation
* SipG est une bibliothèque pour générer et valider des archives aux formats FNTC v4 et SEDA v2 (XML & JSON). La librairie SipG est publiée en Open Source sous [licence libre Apache v2](./doc/license/LICENCE.APACHE_V2).

## Fonctionnalités

La librairie SipG offre les fonctionnalités suivantes : 

* Support des standards FNTC v4, SEDA v2.1, v2.2 & v2.3 et SEDA JSON 2.0
* Génération de SIP (ArchiveTransfer) et de DIP (ArchiveDelivery) 
* Validation optionnelle du SIP ou DIP généré par un profil RNG
* Calcul automatique des empreintes des objets binaires
* Support des tags et des fragments XML étendus
* Identification des formats des objets binaires (via la librairie Droid)
* Lecture et validation d'un référentiel des formats PRONOM, référentiel des formats par défaut
* Support des archives numériques et physiques
* Application automatique de valeurs par défaut raisonnables
* Validation d'une archive existante aux formats FNTC v4 ou SEDA v2.1, v2.2 & v2.3
* Suivi précis des étapes de validation par callback
* Sérialisation/désérialisation du fichier de description (Manifest.xml) au format JSON
* Capacité à générer des archives extrêmement volumineuses (plus de 100 000 objets)
* Support du multi-threads lors de la génération de l'archive
* Documentation Javadoc exhaustive 

## Format SEDA v2

Le standard d'échange de données pour l'archivage SEDA modélise les différentes transactions qui peuvent avoir lieu entre des acteurs dans le cadre de l'archivage de données. 

La documentation complète du SEDA v2 est disponible sur le site de [France Archive](https://francearchives.gouv.fr/seda/).

## Format FNTC v4

Le standard FNTC v4 est un standard d'échange de données élaboré dans le cadre de la [FNTC](https://fntc-numerique.com/fr/accueil.html).

Le standard FNTC v4 a pour principales caractéristiques :
* Compatibilité avec les normes [MEDONA & DEPIP](https://www.archimag.com/archives-patrimoine/2018/04/19/depip-norme-nf-iso-20614-protocole-echange-donnees-interoperabilite) supportées par le [SIAF](https://siaf.hypotheses.org/806) 
* Proximité syntaxique et sémantique avec le standard SEDA 2.1
* Syntaxe non ambigüe en regard du XSD 1.0
* Ontologie de description des unités d'archives réduite et simple
* Extension de l’ontologie autorisée dans un cadre bien défini

Les principales différences entre les formats SEDA v2 et FNTC v4 sont [listées ici](https://github.com/Xelians/sipg/blob/master/doc/assets/Diff_SEDA.md). 

Note. Le standard FNTC v4 est à l'état de draft et n'a pas, à ce jour, été officiellement validé par la FNTC.

## Format SEDA JSON v2

Le standard SEDA JSON est une transposition en JSON de l'ontologie SEDA v2. Le paquet zip contient un manifeste `manifest.json` à la racine et les objets binaires dans le dossier `content/`.

Le standard SEDA JSON a pour principales caractéristiques :
* Couverture de l'ontologie complète du SEDA v2 avec des clés en PascalCase reprenant les noms des éléments XML
* Absence de mécanisme de référence : les objets de données sont déclarés directement dans leur unité d'archive et la hiérarchie s'exprime uniquement par imbrication
* Identifiants `XmlId` optionnels (générés par défaut) pour identifier de manière unique chaque unité d'archive et chaque objet de données, sans introduire de référence
* Ordre des clés imposé (miroir de la séquence du XSD SEDA) qui permet un parsing en streaming en une seule passe
* Validation par un schéma JSON embarqué (structure, clés autorisées, types, longueurs maximales)
* Extension de l'ontologie autorisée dans l'objet `Content`

La documentation complète du standard SEDA JSON est [disponible ici](https://github.com/Xelians/sipg/blob/master/doc/assets/SEDA_JSON.md).

## Architecture fonctionnelle
 
La librairie SipG a pour objectif de faciliter la création et la validation d'archives. Dans un premier temps, l'application de traitement des archives récupère et transforme les données métiers, puis grâce à SipG, génère et valide les SIP (Submission Information Package) dans un format compatible avec celui du système d'archivage.

![Schéma d'architecture](./doc/assets/architecture.png)

## Exemples 

Le répertoire contenant les tests d'intégration fournit de nombreux exemples d'utilisation de la librairie.

### Sélection de la version du service SEDA v2

SipG supporte les versions 2.1, 2.2 et 2.3 de la norme SEDA. 

```
Sedav2Service service21 = Sedav2Service.getInstance(); // Seda 2.1
Sedav2Service service22 = Sedav2Service.getV22Instance(); // Seda 2.2
Sedav2Service service23 = Sedav2Service.getV23Instance(); // Seda 2.3
```

### Création d’une archive SEDA

```
ArchiveUnit unit = new ArchiveUnit();                    // Instancie l’unité d’archive
unit.setBinaryPath(Paths.get("dummy.pdf"));              // Spécifie le fichier de données
unit.addTitle("MyTitle");                                // Spécifie un titre
unit.addTag("This is a tag");                            // Spécifie un mot clé

ArchiveTransfer archiveTransfer = new ArchiveTransfer();          // Instancie l’archive à transférer
archiveTransfer.setArchivalAgreement("My Archival Agreement");    // Spécifie le contrat 
archiveTransfer.setArchivalAgency("AG001", "");                   // Spécifie le service d’archive
archiveTransfer.setTransferringAgency("AG002", "");               // Spécifie le service versant
archiveTransfer.addArchiveUnit(unit);                             // Ajoute l’unité à l’archive

Sedav2Service.getInstance().write(archiveTransfer, Paths.get("seda.zip"));  // Génère le SIP en Seda v2.1
Sedav2Service.getV22Instance().write(archiveTransfer, Paths.get("seda.zip"));  // Génère le SIP en Seda v2.2
Sedav2Service.getV23Instance().write(archiveTransfer, Paths.get("seda.zip"));  // Génère le SIP en Seda v2.3
```

### Création d’une archive au format SEDA à partir d'un fichier CSV

Fichier CSV :
```
dummy.pdf;MyTitle1;tag1
dummy.pdf;MyTitle2;tag2
dummy.pdf;MyTitle3;tag3
dummy.pdf;MyTitle4;tag4
dummy.pdf;MyTitle5;tag5
```
Code :
```
ArchiveTransfer archiveTransfer = new ArchiveTransfer();                   // Instancie l’archive
archiveTransfer.setArchivalAgreement("My Agreement");
archiveTransfer.setArchivalAgency("AG001", "My Archive Agency");
archiveTransfer.setTransferringAgency("AG002", "My Transfer Agency");

try (BufferedReader reader = Files.newBufferedReader(csvPath)) {           // Ouvre le fichier CSV
   CSVParser parser = CSVFormat.DEFAULT.withDelimiter(';').parse(reader);  // Instancie le parser CSV
   for (CSVRecord record : parser) {                                       // Parcours le fichier CSV
       ArchiveUnit unit = new ArchiveUnit();                               // Une archive peut contenir   
       unit.setBinaryPath(Paths.get(record.get(0)));                       // plusieurs unités d'archives 
       unit.addTitle(record.get(1));
       unit.addTag(record.get(2));
       archiveTransfer.addArchiveUnit(unit);                               // Ajout de l'unité à l'archive
   }
}
Sedav2Service.getInstance().write(archiveTransfer, Paths.get("seda.zip"));  // Génère le SIP
```

### Validation d'un fichier XML au format SEDA

```
Path path = Paths.get("seda_small.xml");               // Le fichier XML à valider
Sedav2Service.getInstance().validate(path);            // Validation du fichier en Seda v2.1
Sedav2Service.getV22Instance().validate(path);         // Validation du fichier en Seda v2.2
```

### Validation d'un fichier XML selon un profil RNG

```
Path path = Paths.get("seda_small.xml");               // Le fichier XML à valider
Path rngPath = Paths.get("seda_small.rng");            // Le profil RNG
Validator rng = Validators.getRngValidator(rngPath);   // Création d'un validator RNG
Validators.validate(path, rng);                        // Validation du fichier avec le validateur
```

### Validation complète (structure & xml) avec callback d'une archive au format SEDA

Code :
```
Path input = Paths.get("seda.zip");                    // Archive à valider
Sedav2Config cnf = Sedav2Config.DEFAULT;               // Configuration pour contrôler la validation
Validator val = null;                                  // Validation RNG optionnelle

Sedav2Service.getInstance().validate(input, val, cnf, event -> LOGGER.info(event.toString()));
```

Résultat de la validation :
```
ProgressEvent{id=seda, status=SUCCESS, step=START, message=Archive: seda.zip}
ProgressEvent{id=seda, status=SUCCESS, step=ARCHIVE_EXIST, message=Archive exists}
ProgressEvent{id=seda, status=SUCCESS, step=ARCHIVE_READABLE, message=Archive is readable}
ProgressEvent{id=seda, status=SUCCESS, step=ARCHIVE_UNZIP, message=Archive is opened}
ProgressEvent{id=seda, status=SUCCESS, step=MANIFEST_EXIST, message=Manifest exists}
ProgressEvent{id=seda, status=SUCCESS, step=MANIFEST_SEDA, message=Manifest conforms to SEDA}
ProgressEvent{id=seda, status=SUCCESS, step=MANIFEST_PARSE, message=Manifest is parsed}
ProgressEvent{id=seda, status=SUCCESS, step=BINARY_EXIST, message=Binary object exists: Content/helloworld_1.pdf}
ProgressEvent{id=seda, status=SUCCESS, step=BINARY_FOLDER, message=Binary object folder is valid}
ProgressEvent{id=seda, status=SUCCESS, step=BINARY_SIZE, message=Binary object size is valid}
ProgressEvent{id=seda, status=SUCCESS, step=BINARY_DIGEST, message=Binary object digest is valid}
ProgressEvent{id=seda, status=SUCCESS, step=BINARY_EXIST, message=Binary object exists: Content/helloworld_2.pdf}
ProgressEvent{id=seda, status=SUCCESS, step=BINARY_FOLDER, message=Binary object folder is valid}
ProgressEvent{id=seda, status=SUCCESS, step=BINARY_SIZE, message=Binary object size is valid}
ProgressEvent{id=seda, status=SUCCESS, step=BINARY_DIGEST, message=Binary object digest is valid}
ProgressEvent{id=seda, status=SUCCESS, step=COMPLETE, message=Archive is valid}
```

### Génération et validation d'une archive SEDA JSON

Code :
```
ArchiveTransfer archiveTransfer = new ArchiveTransfer();
archiveTransfer.setArchivalAgreement("IC-000001");
archiveTransfer.setArchivalAgency("AG-000001", "Service des archives");

ArchiveUnit unit = new ArchiveUnit();
unit.addTitle("Dossier individuel — DURAND Paul");
unit.setBinaryPath(Paths.get("dossier_durand.pdf"));
archiveTransfer.addArchiveUnit(unit);

SedaJsonService sedaJsonService = SedaJsonService.getInstance();

// Génération du SIP (manifest.json + content/) 
Path zipPath = Paths.get("sip.zip");
sedaJsonService.write(archiveTransfer, zipPath);

// Validation complète (taille, schéma JSON, ordre des clés, binaires) avec callback
sedaJsonService.validate(zipPath, SedaJsonConfig.DEFAULT, e -> System.out.println(e)); 
```

Le comportement du service peut être modifié via la classe SedaJsonConfigBuilder (formatage du manifeste, mode strict, nombre de threads, taille maximale du manifeste, etc.).

### Désérialisation JSON

Fichier minisip.json :
```
{
   "codeListVersions": {},
   "archivalAgreement": "My Archival Agreement",
   "archivalAgency": {
       "identifier": "AG001"
   },
   "transferringAgency": {
       "identifier": "AG002"
   },
   "archiveUnits": [{
           "binaryPath": "file:///resources/dummy.pdf",
           "binaryVersion": "BinaryMaster_1",
           "digestAlgorithm": "SHA-512",
           "titles": [{ "message": "MyTitle" }],
           "descriptions": [{ "message": "This is a description" }]
       }]
}
```
Code : 
```
Path jsonPath = Paths.get("minisip.json");
ArchiveTransfer archiveTransfer = JsonService.getInstance().read(jsonPath);
```
L'objet archiveTransfer, issu de la désérialisation, peut ainsi être utilisé et modifié pour générer une nouvelle archive. 

### Référentiel des formats PRONOM

Un référentiel des formats est la collection des formats (`FileFormatCollection`) d'un fichier de
signatures DROID. Le service PronomService lit et valide un référentiel envoyé par un client : un
PUID valide et un nom par format, aucun PUID ni ID en double. Les priorités entre formats
(`HasPriorityOverFileFormatID`) sont résolues en PUID. Un référentiel invalide lève une
SipException.

Code :
```
PronomService pronomService = PronomService.getInstance();

// Référentiel envoyé par un client
PronomSignatureFile file = pronomService.parse(Paths.get("fileformats.xml"));
file.fileFormats().forEach(f -> System.out.println(f.puid() + " " + f.name()));

// Référentiel par défaut : le fichier de signatures utilisé pour identifier les formats
PronomSignatureFile defaultFile = pronomService.getDefault();
```

### Configuration du service 

Il est possible de modifier le comportement du service génération des SIPs en sélectionnant les options adéquates dans la classe
SedaConfigBuilder.

Code :
```
SedaConfig config = SedaConfigBuilder.builder()
  .thread(1)          // utilise 1 thread 
  .useMemory(true)    // utilise plus de mémoire pour éviter les fichiers temporaires
  .strict(false)      // ne vérifie pas le strict respect du SEDA
  .build();
...
```

Les fichiers déjà compressés (jpeg, pdf, mp4...) sont stockés tels quels dans le SIP. L'option `storeCompressed(false)` les
compresse à nouveau, pour un destinataire qui n'accepterait pas les entrées ZIP sans compression.

Par défaut, chaque écriture et chaque validation créent leurs propres threads. Une application qui traite plusieurs SIPs en même
temps peut fournir son exécuteur pour limiter le nombre total de threads. SipG ne l'arrête jamais.

Code :
```
ExecutorService executor = Executors.newFixedThreadPool(8);
SedaConfig config = SedaConfigBuilder.builder()
  .executor(executor)
  .build();
```

Ces deux options existent aussi dans `Fntcv4ConfigBuilder` et `SedaJsonConfigBuilder`.

En mode strict (par défaut), un élément du modèle que la version du SEDA ne supporte pas provoque une exception. En mode
non strict, il est omis. Un écouteur permet de connaître les éléments omis et les unités d'archives concernées.

Code :
```
List<OmittedElement> omittedElements = new ArrayList<>();
SedaConfig config = SedaConfigBuilder.builder()
  .strict(false)
  .omissionListener(omittedElements::add)
  .build();
Sedav2Service.getV23Instance().write(archiveTransfer, sipPath, config);
omittedElements.forEach(e -> System.out.println(e.element() + " : " + e.message()));
```

Lorsqu'une unité d'archive est la cause d'une erreur, l'exception est une `ArchiveUnitException` : son message donne
l'identifiant et le titre de l'unité, que la méthode `getArchiveUnit()` permet de retrouver.

### Signatures

Les dates sont spécifiées sans décalage horaire (`withSigningTime(LocalDateTime)`) ou avec
(`withOffsetSigningTime(OffsetDateTime)`). Une signature désigne par
défaut l'objet de l'unité qui la porte et, si aucune empreinte n'est spécifiée, reprend l'empreinte calculée pour cet objet.

Code :
```
Signature signature = new Signature();
signature.addSigner(SignerBuilder.builder()
  .withFullName("Jeanne Martin")
  .withOffsetSigningTime(OffsetDateTime.now())
  .build());
signature.setValidator(validator);
signature.setSignedObject(new DataObjectRef(signedUnit)); // facultatif : objet d'une autre unité
archiveUnit.addSignature(signature);
```

L'élément Signature est supporté en SEDA v2.1 et v2.2, et l'élément SigningInformation en SEDA v2.3.

Le schéma SEDA v2.2 de Vitam tolère aussi l'élément SigningInformation. Par défaut, SipG ne l'écrit pas en SEDA v2.2, car un
destinataire qui utilise un autre schéma peut refuser l'archive. Une option permet de l'écrire.

Code :
```
SedaConfig config = SedaConfigBuilder.builder()
  .seda22SigningInformation(true)
  .build();
Sedav2Service.getV22Instance().write(archiveTransfer, sipPath, config);
```

De même, le bloc libre Extended de SigningInformation n'est écrit en SEDA JSON que si l'option `signingInformationExtended`
de SedaJsonConfigBuilder est activée, car les versions antérieures du schéma SEDA JSON 2.0 le refusent.

## Contribuer au projet
1. Forker le projet Github
2. Créer sa propre branche (git checkout -b newFeature)
3. Commiter les modifications (git commit -am "nouvelle modification")
4. Pusher la branche (git push origin newFeature)
5. Créer une pull request

## Ajouter et déployer une nouvelle release

Après avoir testé la nouvelle release:
* Modifier la version dans le fichier pom.xml
* Commiter les modifications avec le message "Bump to version 1.4"
* Associer un tag à ce commit (voir exemple ci-dessous)
```
git tag -a v1.4 -m "Sipg version 1.4"
git push origin v1.4 or git push origin --tags
```

## Deployer sur Maven Central

* Sur github, exécuter le workflow "Deploy on Maven central" pour déployer automatiquement le package sur Maven Central.

Note.
* Le script de déploiement nécessite un token généré depuis l'interface web du serveur Central Sonatype
* Se connecter à l'interface web du serveur https://central.sonatype.com/
* Aller dans le menu "View User Token" puis "generate user token"  

## Mettre à jour la clé secrète (si nécessaire)

Il est possible de générer une nouvelle clé GPG avec une phrase de passe et d'exporter cette clé privée en version ASCII armor pour l'utiliser sur GitHub :

1. Générez une nouvelle clé GPG
```
gpg --full-generate-key
```
- Type de clé : Sélectionnez RSA et RSA
- Taille de la clé : Utilisez 4096 pour une meilleure sécurité
- Expiration : Choisissez selon vos besoins (0 pour ne jamais expirer)
- Nom, e-mail et commentaire : Fournissez les informations
- Passe phrase : Entrez une passe phrase robuste

2. Pour obtenir l'ID de la clé : 
```
gpg --list-secret-keys --keyid-format=long
```
Le résultat ressemble à ceci :
```
pub   rsa4096 2024-02-02 [SC]
      XXXXXXXXXXXXXXXX
uid   ...
```
où XXXXXXXXXXXXXXXX est l'ID de la clé privée.

3. Exportez la clé privée en format ASCII armor
```
gpg --export-secret-keys --armor KEY_ID | xclip -selection clipboard
```
- Copiez le contenu du presse-papiers dans le secret idoine sur GitHub
- Copiez la passe phrase dans le secret idoine sur GitHub

4. Exporter la clé publique sur un des serveurs de clé utilisé par Sonatype
```
gpg --keyserver hkp://keyserver.ubuntu.com --send-keys XXXXXXXXXXXXXXXX
```
Attendre quelques minutes pour que la clé soit bien enregistrée
```
gpg --keyserver hkp://keyserver.ubuntu.com --receive-keys XXXXXXXXXXXXXXXX
```
