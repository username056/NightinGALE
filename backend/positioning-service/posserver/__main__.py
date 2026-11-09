"""python -m posserver  — 환경 변수는 service.Config.from_env, 문턱값은 POS_*"""
import logging
import os

from .service import Config, Service, settings_from_env

logging.basicConfig(level=os.environ.get("LOG_LEVEL", "INFO"),
                    format="%(asctime)s %(levelname)s %(name)s %(message)s")
Service(Config.from_env(), settings_from_env()).run()
