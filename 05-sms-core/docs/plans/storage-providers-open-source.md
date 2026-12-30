# Plan — fournisseurs open source de stockage objet pour SMS

## Objectif et décision de périmètre

Ajouter au module SMS les quatre fournisseurs open source ci-dessous, en plus d’AIStor qui reste pris en charge :

1. **RustFS** — nouvelle intégration, API S3, licence Apache 2.0.
2. **Garage** — nouvelle intégration, API S3, licence AGPL 3.0.
3. **SeaweedFS** — nouvelle intégration, API S3, licence Apache 2.0.
4. **Ceph RGW** — intégration à finaliser, API S3, LGPL et licences associées.

## Extension demandée : fournisseurs cloud et Azure Stack

Le périmètre du plan est étendu aux fournisseurs demandés : **Google Cloud Storage (GCS)**, **Amazon S3**, **Azure Blob Storage**, **IBM Cloud Object Storage (COS)** et **Microsoft Azure Stack**. GCS possède déjà un adaptateur SMS initial; l’objectif est de le compléter plutôt que d’en créer un second.

L’implémentation doit distinguer les protocoles et les garanties réelles de chaque produit au lieu de déclarer une parité implicite :

| Fournisseur | Intégration envisagée | Points à valider avant le code fournisseur |
|---|---|---|
| GCS | SDK natif déjà intégré | Capacités effectivement supportées, signatures V4, verbes HTTP, durée, version et contraintes de credentials |
| Amazon S3 | API AWS native, en réutilisant les dépendances partagées existantes si compatibles | Région, endpoint, credentials/roles, virtual-host/path-style, URLs présignées et opérations S3 activées |
| Azure Blob Storage | SDK Azure natif (`com.azure:azure-storage-blob`, ajout autorisé) | Authentification, endpoint de compte, SAS, protocoles/permissions/expiration et version de service |
| IBM COS | API S3-compatible si les APIs SMS requises sont couvertes | Endpoint régional, signature, comportement S3 et limites documentées par COS |
| Microsoft Azure Stack Hub | SDK Blob natif avec endpoint compatible Stack | Version REST Blob fournie par configuration dans un champ persistant dédié `apiVersion`, endpoints DNS/TLS et méthodes d’authentification disponibles |

Les éléments « API native » et « API S3-compatible » sont des orientations, non des garanties : confirmer les fonctionnalités et versions à partir de la documentation officielle correspondant à la cible retenue. Ne pas ajouter de dépendance Maven sans accord explicite.

### Priorité de réalisation : API d’URL présignée

L’API actuelle de SMS ne génère qu’une URL de lecture à durée fixe. L’étendre de manière rétrocompatible afin d’exprimer les options réellement communes et utiles : méthode HTTP autorisée, durée d’expiration bornée, identifiant de version et paramètres de réponse tels que le type de contenu ou le nom de téléchargement, lorsque le fournisseur le permet. Ajouter aussi l’URL présignée d’envoi direct si elle peut être exposée sans transférer le corps du fichier par SMS. Pour chaque fournisseur, définir explicitement les verbes pris en charge, les limites d’expiration, les permissions et la sémantique; une option non supportée doit produire une erreur explicite plutôt qu’être ignorée. Les URLs et leurs paramètres signés sont des secrets temporaires : ne pas les journaliser.

### Ordre d’exécution révisé

1. **Portée confirmée :** implémenter le contrat objet SMS commun, puis des endpoints REST SMS propres à chaque fournisseur uniquement pour les capacités absentes du socle (par exemple multipart, lifecycle et policies). La cible Azure Stack Hub est confirmée; sa version REST Blob peut être définie par tenant (`apiVersion`) ou dans la configuration SMS. Les verbes et cas d’usage de présignature sont définis par le DTO commun et les capacités de chaque fournisseur.
2. Documenter une matrice par fournisseur/capacité, couvrant buckets, objets, tags, métadonnées, versions, multipart/direct upload et présignature. Distinguer support natif, compatibilité partielle, simulation côté SMS et non-support. N’annoncer aucun support sans implémentation réelle.
3. **Socle cloud — implémenté, validation humaine requise :** le POST présigné expose GET/PUT/DELETE/HEAD pour GCS, Azure Blob/Stack et les adaptateurs S3. Les paramètres globaux sont bindés depuis `storage-service.yml`; les credentials et options propres au tenant restent dans la configuration persistée. Valider les chemins, permissions et clients avec les fournisseurs réels.
4. **Revue unifiée — en cours :** Ceph RGW utilise maintenant le même adaptateur S3 partagé que les autres fournisseurs compatibles. Les réponses de métadonnées et les demandes de suppression sont des DTO SMS neutres; la route historique de suppression est conservée et une route batch accepte les clés complètes et versions.
5. **APIs spécifiques confirmées — en cours :** commencer par multipart pour les fournisseurs raccordés à `S3CompatibleStorageService`, puis lifecycle et bucket policies. Les premières routes SMS multipart couvrent l’initiation, la génération d’URL présignée par part, la complétion et l’abandon. AIStor conserve son adaptateur MinIO distinct et ne prend pas encore en charge ces routes; lifecycle et bucket policies restent à implémenter après vérification de leur compatibilité effective par fournisseur.
6. Vérifier les configurations YAML, l’énumération, les migrations, l’UI, les erreurs et les intégrations réelles; maintenir les adaptateurs existants sans régression.

Le contrat SMS actuel n’expose qu’un sous-ensemble des APIs fournisseurs et contient des types MinIO. Si « toutes les APIs » signifie aussi les APIs d’administration ou les fonctions spécifiques à chaque fournisseur, il faut créer des surfaces API distinctes par capacité; elles ne doivent pas être entassées dans `IObjectStorageService` comme un contrat universel artificiel.

Le parc comprend AIStor, RustFS, Garage, SeaweedFS, Ceph RGW et Google Cloud Storage. AIStor est le produit commercial de MinIO, sous MinIO Software License; il ne fait pas partie des quatre solutions open source sélectionnées. Selon l’appréciation fournie, RustFS est l’excellent candidat, Garage léger et intéressant, SeaweedFS polyvalent et Ceph très robuste mais complexe. RustFS, Garage et SeaweedFS sont déployables par Docker; Ceph nécessite un déploiement Ceph. GCS est un fournisseur cloud propriétaire intégré séparément via son API native.

**Avancement :** Garage et SeaweedFS sont raccordés au contrat SMS via le client AWS S3 partagé. GCS est raccordé au contrat SMS via le SDK natif `google-cloud-storage`; les tags sont stockés sous forme de métadonnées personnalisées réservées au SMS. LakeFS et OpenIO ont été retirés; des scripts SQL distincts documentent la migration des valeurs persistées. Ces changements de configuration ne transfèrent pas les objets.

**LakeFS est retiré de SMS et remplacé par Garage** : LakeFS est une couche de versionnement de données, pas un stockage objet S3 autonome. Garage utilise ici le client S3 partagé; la migration de type de configuration est décrite dans `docs/migrations/replace-lakefs-with-garage.sql`. Ce changement de configuration ne copie pas les objets d’un stockage LakeFS vers Garage.

**OpenIO est retiré** : l’ancien adaptateur SMS utilisait le SDK MinIO contre un endpoint S3; ses opérations ont été remplacées par un adaptateur SeaweedFS basé sur le client S3 AWS partagé.

## État constaté dans le code

- `IEnumStorage.Types` contient `AISTOR`, `GARAGE`, `SEAWEEDFS`, `CEPH`, `GCS`, `AMAZON_S3`, `IBM_COS`, `AZURE_BLOB` et `AZURE_STACK` dans `01-wams-stack/02-service-stack-shared/src/main/java/eu/isygoit/enums/IEnumStorage.java`. Garage et SeaweedFS utilisent l’API S3 partagée; GCS et Azure utilisent leurs SDK natifs.
- Le routage est dynamique : `StorageFactoryService` dérive le nom Spring du bean depuis `IEnumStorage.Types.meaning()`.
- AIStor s’appuie sur le client partagé du module `service-stack-storage`, basé sur le SDK Java MinIO pour communiquer avec l’API S3. Le déploiement Compose local utilise déjà l’image `quay.io/minio/aistor/minio` et monte un fichier de licence.
- `CephApiService` utilise `MinioClient`; Garage et SeaweedFS s’appuient sur l’API S3 AWS partagée.
- Plusieurs opérations des adaptateurs historiques ne respectaient pas le contrat commun; l’adaptateur Garage utilise les opérations S3 partagées et fournit métadonnées, URLs présignées, versionnement et listing des buckets.
- Le contrat SMS expose maintenant `ObjectDeleteRequestDto` et `StorageObjectMetadataDto`; les DTO internes MinIO/S3 restent confinés aux implémentations qui en ont besoin.
- `StorageConfig.type` est stocké comme chaîne de caractères; `IEnumStorage.STR_ENUM_SIZE` vaut 32. Les anciens noms d’enum persistés doivent être convertis avant le démarrage du code qui utilise les nouveaux noms.
- `StorageConfigService.afterUpdate()` rafraîchit les connexions AIStor, Garage, SeaweedFS, GCS, Amazon S3, IBM COS et Azure. Les caches des SDK natifs sont invalidés lors de la mise à jour ou suppression de leur configuration.
- `StorageConfigDto` et le formulaire Vaadin exposent maintenant `region` (utilisée à la création des buckets GCS); `namespace` reste une propriété du modèle JPA seulement.
- Le nouveau GCS utilise le projet comme `userName`, la clé JSON du compte de service dans `password` et `https://storage.googleapis.com` comme endpoint. Les réponses DTO et le `toString()` de l’entité masquent désormais les secrets; la migration PostgreSQL qui élargit la colonne `PASSWORD` est documentée séparément.
- Ceph RGW passe par `SmsCephApiService` et l’API AWS S3 partagée, avec endpoint/région/style d’accès issus des propriétés globales ou des réglages tenant; son ancienne implémentation SMS directe MinIO a été retirée.
- Les noms d’enum ont été normalisés (`AISTOR`, `GARAGE`, `SEAWEEDFS`, `CEPH`, `GCS`, `AMAZON_S3`, `IBM_COS`, `AZURE_BLOB`, `AZURE_STACK`). Exécuter `docs/migrations/rename-storage-provider-enums.sql` après sauvegarde et inspection des lignes avant de démarrer la nouvelle version.
- Les URLs présignées AIStor utilisent maintenant les mêmes options et plafonds configurables que les autres adaptateurs; les options S3 sont transmises à l’API AIStor partagée.
- Les adaptateurs raccordés à `S3CompatibleStorageService` disposent de routes SMS multipart dédiées : création d’un upload, URL présignée par part, complétion et abandon. Les URLs de parts respectent les limites d’expiration de la configuration SMS; la complétion vérifie les ETags, les numéros de part et les doublons. AIStor et les adaptateurs natifs GCS/Azure ne sont pas encore raccordés aux opérations multipart.
- Aucun répertoire de tests n’a été trouvé dans `05-sms-core`. Le module `service-stack-storage` fournit des tests existants du client SDK MinIO et du routage, mais ceux-ci ne couvrent pas les adaptateurs SMS.

## Étapes d’implémentation

### 1. Valider les fournisseurs et leur matrice de capacités

- Confirmer les exigences de déploiement (cluster ou instance seule, volumétrie, haute disponibilité, contraintes licence et exploitation) pour RustFS, Garage, SeaweedFS et Ceph RGW.
- Valider sur des versions identifiées, avec des environnements de test, les opérations exigées par SMS : upload/download, suppression simple et multiple, listage d’objets et de buckets, tags, métadonnées, versionnement, URL présignée.
- Établir pour chaque fournisseur les fonctions natives, celles supportées par compatibilité S3 et celles non prises en charge. Le contrat applicatif ne doit jamais simuler un succès pour une opération indisponible.
- Confirmer les licences retenues : Apache 2.0 pour RustFS et SeaweedFS, AGPL 3.0 pour Garage, LGPL et licences associées pour Ceph. Valider les contraintes de distribution et d’exploitation, en particulier liées à AGPL et aux licences composant Ceph.
- Établir pour chaque produit la méthode Docker/déploiement et les versions supportées; Ceph doit être traité comme un déploiement de cluster distinct et plus complexe.
- Demander l’accord humain avant toute nouvelle dépendance Maven.

**Sortie attendue :** matrice de capacités approuvée, versions cibles et profils de déploiement des quatre fournisseurs à intégrer/finaliser.

### 2. Rendre le contrat SMS indépendant des SDK fournisseurs

- Remplacer dans `IObjectStorageService` et les surfaces associées les types MinIO exposés par des paramètres/résultats propres au domaine SMS, notamment pour la suppression multiple et les métadonnées.
- Préserver les DTO REST existants autant que possible; traiter explicitement les opérations non supportées (erreur métier explicite ou capacité signalée), plutôt que `null` ou `""`.
- Normaliser les exceptions avec un type stockage générique tout en conservant la cause et le contexte fournisseur.
- Documenter les sémantiques communes : clé objet complète, nom de bucket, tags, identifiant de version et résultat des suppressions partielles.

**Fichiers principalement concernés :** `03-sms-starter-parent/.../service/IObjectStorageService.java`, `controller/ObjectStorageController.java`, `ICephApiService` et les DTO/exception concernés de `02-sms-shared`.

### 3. Fiabiliser le routage, la configuration et le cache client

- Garder `StorageFactoryService` comme point de routage, en vérifiant que le nom de bean et la signification de chaque type sont cohérents.
- Le cache S3 utilise maintenant une clé fournisseur + tenant et une map concurrente, évitant la réutilisation croisée entre Garage et SeaweedFS. `afterUpdate()` recharge le client Garage/SeaweedFS correspondant.
- Centraliser la construction des clients S3 compatibles lorsque la matrice de capacités le permet, sans copier plusieurs implémentations de bas niveau.
- Étendre `StorageConfig.type` à 32 caractères et fournir une migration de schéma sûre. Les migrations SQL requièrent un inventaire et une mise à jour explicite de la configuration avant de convertir les anciennes valeurs `LAKEFS_STORAGE` et `OPENIO_STORAGE`.
- Ne modifier les champs JPA, DTO et formulaire UI que si la matrice validée montre qu’une option de connexion manque.

**Fichiers principalement concernés :** `01-sms-jpa/.../model/StorageConfig.java`, `02-service-stack-shared/.../IEnumStorage.java` (dépôt voisin), `03-sms-starter-parent/.../factory/StorageFactoryService.java`, `service/impl/StorageConfigService.java`, configuration des clients, les mappers et les formulaires de `04-sms-starter-ui`.

### 4. Préserver AIStor et finaliser Ceph RGW

- Conserver AIStor sur son chemin actuellement fonctionnel et vérifier qu’aucun changement de contrat ne modifie son comportement. Le type applicatif est `AISTOR`; convertir les anciennes valeurs `AI_STOR_STORAGE` persistées au moyen de la migration documentée. L’UI affiche AIStor et le routage cible `AIStorStorageService`.
- Vérifier que les déploiements disposent d’une licence AIStor valide et adaptée à leur usage. Ne pas versionner ni inclure de fichier de licence ou de secret dans le dépôt.
- Remplacer le copier-coller Ceph par un adaptateur Ceph RGW explicite, fondé sur la compatibilité S3 uniquement pour les appels effectivement validés.
- Implémenter les capacités contractuelles promises par Ceph; signaler proprement celles qui ne sont pas supportées dans la configuration RGW choisie.
- Retirer les valeurs de retour factices et corriger le versionnement pour qu’il configure réellement le bucket ou retourne une erreur de capacité.

**Fichiers principalement concernés :** `AIStorStorageService.java`, `CephStorageService.java`, `CephApiService.java`, les interfaces correspondantes et le mappage de configuration S3.

### 5. Ajouter RustFS comme adaptateur dédié

- Garage et SeaweedFS sont implémentés avec un adaptateur SMS S3 commun, des clients API typés par fournisseur, des types d’énumération et libellés de configuration dédiés.
- Introduire le type `RUSTFS_STORAGE` dans l’énumération commune et son bean SMS.
- Implémenter l’adaptateur RustFS dans `03-sms-starter-parent/.../service/impl`, avec validation des différences S3 identifiées à l’étape 1.
- Réutiliser le client déjà disponible uniquement si les essais prouvent qu’il couvre les opérations SMS requises; sinon, présenter la dépendance Maven envisagée et demander approbation avant de l’ajouter.
- Ajouter les libellés de types et messages nécessaires dans les ressources i18n et les vues de configuration.

**Fichiers principalement concernés :** `01-wams-stack/02-service-stack-shared/.../IEnumStorage.java`, nouveau `RustFSStorageService` et adaptateurs associés dans le starter parent, `StorageConfigService.java`, les fichiers `messages_*.properties` de `04-sms-starter-ui`.

### 6. Retirer OpenIO sans casser les configurations existantes

- LakeFS et son type enum ont été retirés; appliquer `docs/migrations/replace-lakefs-with-garage.sql` après inventaire et mise à jour des URL/identifiants de chaque configuration concernée.
- Inventorier les lignes `OPENIO_STORAGE`, mettre à jour leur URL et leurs clés d’accès pour SeaweedFS, puis appliquer `docs/migrations/replace-openio-with-seaweedfs.sql` avant de démarrer la version qui ne contient plus l’enum OpenIO.
- Le script migre uniquement les configurations; il ne copie pas les buckets ni les objets. Prévoir et valider le transfert des données séparément.
- Vérifier les impacts des valeurs d’énumération sur les données JPA, les DTO, l’API et les filtres Vaadin.

## Validation humaine prévue

Ne pas créer de nouveaux tests automatisés pendant l’implémentation. Faire compléter ou exécuter par l’humain les vérifications existantes et les essais d’intégration sur des instances réelles ou éphémères :

- AIStor : non-régression des opérations déjà utilisées contre une instance licenciée.
- Ceph RGW, RustFS, SeaweedFS et Garage : test bout-en-bout pour chaque capacité retenue dans la matrice.
- Configuration : créer/modifier un fournisseur, vérifier l’invalidation du cache, redémarrer puis relire la configuration, et vérifier la persistance du nouveau type en base.
- Compatibilité : requêtes REST, tags et chemin objet identiques pour les opérations communes; exécuter les migrations de configuration LakeFS et OpenIO documentées et définir séparément le transfert des objets.
- Erreurs : opération non supportée, endpoint inaccessible, identifiants invalides et échec partiel d’une suppression multiple doivent être remontés sans résultat de succès trompeur.

## Références de sélection consultées

Consultées le 30 décembre 2026; à revalider au moment de l’implémentation.

- Ceph Object Gateway, API objet S3/Swift : https://docs.ceph.com/en/latest/radosgw/
- Licence du dépôt Ceph : https://github.com/ceph/ceph
- Produit et API S3 AIStor : https://www.min.io/product/aistor/s3-api
- MinIO Software License AIStor : https://docs.min.io/license/
- Dépôt lakeFS (déclare « source-available » et BSL 1.1) : https://github.com/treeverse/lakeFS
- Ancien dépôt public OpenIO SDS (contient les licences AGPLv3/LGPLv3) : https://github.com/gdelaporte/oio-sds
- Dépôt et licence RustFS (Apache 2.0) : https://github.com/rustfs/rustfs
- Dépôt et licence SeaweedFS (Apache 2.0) : https://github.com/seaweedfs/seaweedfs
- Dépôt officiel Garage (décrit un stockage objet distribué compatible S3, sous AGPLv3) : https://git.deuxfleurs.fr/Deuxfleurs/garage
