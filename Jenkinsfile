pipeline {
    agent { label 'android' }

    triggers {
        pollSCM('H/5 * * * *')
    }

    options {
        disableConcurrentBuilds()
        timeout(time: 30, unit: 'MINUTES')
    }

    stages {
        stage('Build APKs') {
            steps {
                sh './gradlew --no-daemon :app:assembleDebug :app:assembleRelease'
            }
        }
        stage('Archive APKs') {
            steps {
                archiveArtifacts artifacts: 'app/build/outputs/apk/debug/*.apk,app/build/outputs/apk/release/*.apk',
                    fingerprint: true, onlyIfSuccessful: true
            }
        }
    }
}
