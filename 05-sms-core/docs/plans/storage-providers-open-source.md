# Plan — fournisseurs open source de stockage objet pour SMS

## Objectif et décision de périmètre

Ajouter au module SMS les quatre fournisseurs open source ci-dessous, en plus d’AIStor qui reste pris en charge :

1. **RustFS** — nouvelle intégration, API S3, licence Apache 2.0.
2. **Garage** — nouvelle intégration, API S3, licence AGPL 3.0.
3. **SeaweedFS** — nouvelle intégration, API S3, licence Apache 2.0.
4. **Ceph RGW** — intégration à finaliser, API S3, LGPL et licences associées.

Le parc cible comptera donc cinq fournisseurs : **AIStor**, RustFS, Garage, SeaweedFS et Ceph RGW. AIStor est le produit commercial de MinIO, sous MinIO Software License; il ne fait pas partie des quatre solutions open source. Selon l’appréciation fournie, RustFS est l’excellent candidat, Garage léger et intéressant, SeaweedFS polyvalent et Ceph très robuste mais complexe. RustFS, Garage et SeaweedFS sont déployables par Docker; Ceph nécessite un déploiement Ceph. L’étape de validation confirmera leurs capacités précises face au contrat SMS avant implémentation.

**LakeFS est exclu** : son dépôt le décrit comme un outil de versionnement de données au-dessus d’un stockage objet et indique la licence Business Source License 1.1. Il peut faire l’objet d’une intégration distincte si le versionnement de data lakes devient un besoin explicite.

**OpenIO est exclu** : OpenIO SDS est un stockage objet historique; un instantané public du projet expose des fichiers AGPLv3/LGPLv3. L’implémentation SMS existante ne constitue pas un client OpenIO spécifique : elle appelle le SDK Java MinIO contre un endpoint S3.

## État constaté dans le code

- `IEnumStorage.Types` contient déjà `AI_STOR_STORAGE`, `CEPH_STORAGE`, `LAKEFS_STORAGE` et `OPENIO_STORAGE` dans `01-wams-stack/02-service-stack-shared/src/main/java/eu/isygoit/enums/IEnumStorage.java`. Le code SMS route maintenant la valeur persistée `AI_STOR_STORAGE` vers le bean AIStor afin de conserver la compatibilité des configurations.
- Le routage est dynamique : `StorageFactoryService` dérive le nom Spring du bean depuis `IEnumStorage.Types.meaning()`.
- AIStor s’appuie sur le client partagé du module `service-stack-storage`, basé sur le SDK Java MinIO pour communiquer avec l’API S3. Le déploiement Compose local utilise déjà l’image `quay.io/minio/aistor/minio` et monte un fichier de licence.
- `CephApiService`, `LakeFSApiService` et `OpenIOApiService` construisent et appellent tous `MinioClient`; ils ne parlent donc pas à trois APIs Java distinctes. Les classes LakeFS/OpenIO reprennent en grande partie les appels MinIO.
- Plusieurs opérations ne respectent pas le contrat commun : les adaptateurs Ceph/LakeFS/OpenIO retournent `null` pour les métadonnées et une chaîne vide pour les URL présignées; leur opération de versionnement rappelle la création du bucket. `LakeFSApiService.getBuckets()` retourne `null`.
- `IObjectStorageService` expose des types MinIO (`io.minio.messages.DeleteObject`, `MetaData` du module S3) et `ObjectStorageController` construit directement des objets MinIO. Le contrat n’est donc pas neutre vis-à-vis du fournisseur.
- `StorageConfig.type` est stocké comme chaîne de caractères avec une longueur `IEnumStorage.STR_ENUM_SIZE` de 16. `SEAWEEDFS_STORAGE` dépasse cette taille et requiert un ajustement compatible du schéma.
- `StorageConfigService.afterUpdate()` rafraîchit la connexion AIStor. Le cache partagé des clients S3 est indexé par tenant seulement; un changement de fournisseur ou d’endpoint peut ainsi réutiliser un client construit pour une ancienne configuration.
- `StorageConfigDto` et le formulaire Vaadin ne reprennent que tenant, type, identifiant, secret et URL; le modèle JPA contient aussi `namespace` et `region`. Les champs additionnels ne doivent être exposés que si les fournisseurs retenus en ont besoin.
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

**Fichiers principalement concernés :** `03-sms-starter-parent/.../service/IObjectStorageService.java`, `controller/ObjectStorageController.java`, les interfaces `ICephApiService`, `ILakeFSApiService`, `IOpenIOApiService` (à retirer après migration), et les DTO/exception concernés de `02-sms-shared`.

### 3. Fiabiliser le routage, la configuration et le cache client

- Garder `StorageFactoryService` comme point de routage, en vérifiant que le nom de bean et la signification de chaque type sont cohérents.
- Remplacer le cache indexé par tenant seul par une clé qui distingue au minimum le fournisseur et la configuration; invalider/rafraîchir correctement l’entrée après changement d’URL, d’identifiants ou de type.
- Centraliser la construction des clients S3 compatibles lorsque la matrice de capacités le permet, sans copier quatre implémentations de bas niveau.
- Étendre `StorageConfig.type` pour accueillir `SEAWEEDFS_STORAGE` (ou choisir un identifiant persistant plus court), puis fournir une migration de schéma sûre. Conserver la compatibilité des valeurs déjà persistées `LAKEFS_STORAGE` et `OPENIO_STORAGE` pendant la transition; ne pas les supprimer avant inventaire des configurations et stratégie de migration.
- Ne modifier les champs JPA, DTO et formulaire UI que si la matrice validée montre qu’une option de connexion manque.

**Fichiers principalement concernés :** `01-sms-jpa/.../model/StorageConfig.java`, `02-service-stack-shared/.../IEnumStorage.java` (dépôt voisin), `03-sms-starter-parent/.../factory/StorageFactoryService.java`, `service/impl/StorageConfigService.java`, configuration des clients, les mappers et les formulaires de `04-sms-starter-ui`.

### 4. Préserver AIStor et finaliser Ceph RGW

- Conserver AIStor sur son chemin actuellement fonctionnel et vérifier qu’aucun changement de contrat ne modifie son comportement. Le code SMS conserve le nom d’enum `AI_STOR_STORAGE` pour les données existantes, mais affiche AIStor et route vers `AIStorStorageService`.
- Vérifier que les déploiements disposent d’une licence AIStor valide et adaptée à leur usage. Ne pas versionner ni inclure de fichier de licence ou de secret dans le dépôt.
- Remplacer le copier-coller Ceph par un adaptateur Ceph RGW explicite, fondé sur la compatibilité S3 uniquement pour les appels effectivement validés.
- Implémenter les capacités contractuelles promises par Ceph; signaler proprement celles qui ne sont pas supportées dans la configuration RGW choisie.
- Retirer les valeurs de retour factices et corriger le versionnement pour qu’il configure réellement le bucket ou retourne une erreur de capacité.

**Fichiers principalement concernés :** `AIStorStorageService.java`, `CephStorageService.java`, `CephApiService.java`, les interfaces correspondantes et le mappage de configuration S3.

### 5. Ajouter RustFS, Garage et SeaweedFS comme adaptateurs dédiés

- Introduire les types `RUSTFS_STORAGE`, `GARAGE_STORAGE` et `SEAWEEDFS_STORAGE` dans l’énumération commune et des beans nommés selon la convention déjà utilisée par `StorageFactoryService`.
- Implémenter trois adaptateurs séparés dans `03-sms-starter-parent/.../service/impl`, avec leurs paramètres endpoint/credentials distincts et une gestion explicite des différences S3 relevées à l’étape 1.
- Réutiliser le client déjà disponible uniquement si les essais prouvent qu’il couvre les opérations SMS requises; sinon, présenter la dépendance Maven envisagée et demander approbation avant de l’ajouter.
- Ajouter les libellés de types et messages nécessaires dans les ressources i18n et les vues de configuration.

**Fichiers principalement concernés :** `01-wams-stack/02-service-stack-shared/.../IEnumStorage.java`, nouveaux `RustFSStorageService`/`GarageStorageService`/`SeaweedFSStorageService` et adaptateurs associés dans le starter parent, `StorageConfigService.java`, les fichiers `messages_*.properties` de `04-sms-starter-ui`.

### 6. Retirer LakeFS/OpenIO sans casser les configurations existantes

- Rechercher les configurations persistées utilisant `LAKEFS_STORAGE` ou `OPENIO_STORAGE` avant de retirer leurs beans ou leurs valeurs d’énumération.
- Si aucune configuration n’est utilisée, supprimer les anciens adaptateurs et nettoyer les valeurs/types uniquement avec une migration vérifiée.
- Si des configurations existent, prévoir leur conversion assistée vers le fournisseur choisi et documenter les incompatibilités fonctionnelles; garder une erreur explicite plutôt qu’un routage silencieux.
- Ne pas convertir automatiquement les configurations LakeFS/OpenIO vers RustFS, Garage ou SeaweedFS : leurs données et capacités doivent être migrées/validées séparément.
- Vérifier les impacts des valeurs d’énumération sur les données JPA, les DTO, l’API et les filtres Vaadin.

## Validation humaine prévue

Ne pas créer de nouveaux tests automatisés pendant l’implémentation. Faire compléter ou exécuter par l’humain les vérifications existantes et les essais d’intégration sur des instances réelles ou éphémères :

- AIStor : non-régression des opérations déjà utilisées contre une instance licenciée.
- Ceph RGW, RustFS, SeaweedFS et Garage : test bout-en-bout pour chaque capacité retenue dans la matrice.
- Configuration : créer/modifier un fournisseur, vérifier l’invalidation du cache, redémarrer puis relire la configuration, et vérifier la persistance du nouveau type en base.
- Compatibilité : requêtes REST, tags et chemin objet identiques pour les opérations communes; stratégie documentée pour anciennes configurations LakeFS/OpenIO.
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
